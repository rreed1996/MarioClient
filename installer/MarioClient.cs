// MarioClient installer, updater and launcher.
//
// Downloads into the folder it is run from:
//   runtime\jdk\           Java 21 JDK (Temurin)
//   runtime\apache-ant-*\  Apache Ant
//   client\                the source from GitHub, built there
// Later runs rebuild only when the branch has a new commit.
//
// The branch is "bot" (stable) unless branch.txt beside the exe names
// another; the client's "Install beta" makes such a copy in beta\ (with
// branch.txt saying beta). A copy like that uses the Java and Ant of the
// installer one folder up when there is one, instead of its own.
//
// Options: --update, --no-launch.
// Built with the .NET Framework 4 compiler (build.bat), so C# 5 only.

using System;
using System.Diagnostics;
using System.IO;
using System.IO.Compression;
using System.Net;
using System.Text;

class MarioClientInstaller {
    const string Repo = "rreed1996/MarioClient";
    static string Branch = "bot";
    const string JdkUrl = "https://api.adoptium.net/v3/binary/latest/21/ga/windows/x64/jdk/hotspot/normal/eclipse";
    /* Any Ant 1.10 builds the client. Apache's main download site only keeps
     * the newest release, so its archive (which keeps them all) is the fallback. */
    static readonly string[] AntUrls = {
	"https://dlcdn.apache.org/ant/binaries/apache-ant-1.10.18-bin.zip",
	"https://archive.apache.org/dist/ant/binaries/apache-ant-1.10.18-bin.zip",
	"https://archive.apache.org/dist/ant/binaries/apache-ant-1.10.15-bin.zip",
    };
    const string UserAgent = "MarioClient-Installer";

    static string Root, Runtime, ClientDir, ParentRuntime;

    static int Main(string[] args) {
	bool force = false, launch = true;
	foreach(string a in args) {
	    if(a == "--update") force = true;
	    else if(a == "--no-launch") launch = false;
	}
	Root = Path.GetDirectoryName(Path.GetFullPath(System.Reflection.Assembly.GetExecutingAssembly().Location));
	Runtime = Path.Combine(Root, "runtime");
	ClientDir = Path.Combine(Root, "client");
	string up = Path.GetDirectoryName(Root);
	ParentRuntime = (up != null) ? Path.Combine(up, "runtime") : null;
	Branch = ReadBranch();
	Console.Title = (Branch == "bot") ? "MarioClient" : ("MarioClient " + Branch);
	try {
	    /* GitHub and the downloads need TLS 1.2. */
	    UseModernTls();
	    Console.WriteLine("MarioClient in " + Root + ((Branch == "bot") ? "" : (" (branch " + Branch + ")")));
	    Directory.CreateDirectory(Runtime);
	    string java = EnsureJdk();
	    string ant = EnsureAnt();
	    UpdateClient(java, ant, force);
	    if(launch)
		Launch(java);
	    return 0;
	} catch(Exception e) {
	    Console.WriteLine();
	    Console.WriteLine("Something went wrong: " + e.Message);
	    Console.WriteLine("Press Enter to close.");
	    Console.ReadLine();
	    return 1;
	}
    }

    /* Java and Ant */

    /** branch.txt beside the exe, or "bot". */
    static string ReadBranch() {
	string f = Path.Combine(Root, "branch.txt");
	if(!File.Exists(f))
	    return "bot";
	string b = File.ReadAllText(f).Trim();
	foreach(char c in b) {
	    if(!(char.IsLetterOrDigit(c) || (c == '-') || (c == '_') || (c == '.') || (c == '/')))
		return "bot";
	}
	return (b.Length > 0) ? b : "bot";
    }

    /** The JDK's home folder (containing bin\java.exe), or null: ours, else the parent installer's. */
    static string FindJdk() {
	string home = FindJdk(Runtime);
	if((home == null) && (ParentRuntime != null))
	    home = FindJdk(ParentRuntime);
	return home;
    }

    static string FindJdk(string runtime) {
	string dir = Path.Combine(runtime, "jdk");
	if(!Directory.Exists(dir))
	    return null;
	foreach(string d in Directory.GetDirectories(dir)) {
	    if(File.Exists(Path.Combine(d, "bin", "javac.exe")))
		return d;
	}
	return null;
    }

    static string EnsureJdk() {
	string home = FindJdk();
	if(home != null)
	    return home;
	Console.WriteLine("Getting Java 21 (first run only)...");
	string zip = Path.Combine(Runtime, "jdk.zip");
	Download(new string[] {JdkUrl}, zip);
	string dir = Path.Combine(Runtime, "jdk");
	if(Directory.Exists(dir))
	    Directory.Delete(dir, true);
	Console.WriteLine("Unpacking Java...");
	ZipFile.ExtractToDirectory(zip, dir);
	File.Delete(zip);
	home = FindJdk();
	if(home == null)
	    throw new Exception("the Java download did not contain a JDK");
	return home;
    }

    /** runtime\apache-ant-*\bin\ant.bat, whichever version is there, or null: ours, else the parent installer's. */
    static string FindAnt() {
	string bat = FindAnt(Runtime);
	if((bat == null) && (ParentRuntime != null))
	    bat = FindAnt(ParentRuntime);
	return bat;
    }

    static string FindAnt(string runtime) {
	if(!Directory.Exists(runtime))
	    return null;
	foreach(string d in Directory.GetDirectories(runtime, "apache-ant-*")) {
	    string bat = Path.Combine(d, "bin", "ant.bat");
	    if(File.Exists(bat))
		return bat;
	}
	return null;
    }

    static string EnsureAnt() {
	string bat = FindAnt();
	if(bat != null)
	    return bat;
	Console.WriteLine("Getting Apache Ant (first run only)...");
	string zip = Path.Combine(Runtime, "ant.zip");
	Download(AntUrls, zip);
	Console.WriteLine("Unpacking Ant...");
	ZipFile.ExtractToDirectory(zip, Runtime);
	File.Delete(zip);
	bat = FindAnt();
	if(bat == null)
	    throw new Exception("the Ant download did not contain ant.bat");
	return bat;
    }

    /* The client */

    static string Built() {
	return Path.Combine(ClientDir, "bin", "hafen.jar");
    }

    /** The newest commit on the branch, or null if GitHub can't be reached. */
    static string LatestCommit() {
	try {
	    HttpWebRequest req = (HttpWebRequest)WebRequest.Create("https://api.github.com/repos/" + Repo + "/commits/" + Branch);
	    req.UserAgent = UserAgent;
	    req.Accept = "application/vnd.github.sha";
	    req.Timeout = 20000;
	    using(WebResponse rsp = req.GetResponse())
	    using(StreamReader r = new StreamReader(rsp.GetResponseStream(), Encoding.ASCII)) {
		string sha = r.ReadToEnd().Trim();
		return (sha.Length >= 7) ? sha : null;
	    }
	} catch(Exception e) {
	    Console.WriteLine("Could not check for updates (" + e.Message + ").");
	    return null;
	}
    }

    static void UpdateClient(string java, string ant, bool force) {
	string stamp = Path.Combine(ClientDir, ".mario-commit");
	string have = File.Exists(stamp) ? File.ReadAllText(stamp).Trim() : null;
	bool built = File.Exists(Built());
	Console.WriteLine("Checking for updates...");
	string latest = LatestCommit();
	if(latest == null) {
	    if(built) {
		Console.WriteLine("Starting the installed client as it is.");
		return;
	    }
	    throw new Exception("GitHub can't be reached and the client isn't installed yet");
	}
	if(built && !force && (latest == have)) {
	    Console.WriteLine("Up to date (" + latest.Substring(0, 7) + ").");
	    return;
	}
	Console.WriteLine((have == null) ? "Installing the client..." : ("Updating " + have.Substring(0, Math.Min(7, have.Length)) + " -> " + latest.Substring(0, 7) + "..."));
	string zip = Path.Combine(Root, "client-src.zip");
	string tmp = Path.Combine(Root, "client-src");
	Download("https://github.com/" + Repo + "/archive/" + latest + ".zip", zip);
	if(Directory.Exists(tmp))
	    Directory.Delete(tmp, true);
	ZipFile.ExtractToDirectory(zip, tmp);
	File.Delete(zip);
	string[] tops = Directory.GetDirectories(tmp);
	if(tops.Length != 1)
	    throw new Exception("unexpected source download layout");
	Directory.CreateDirectory(ClientDir);
	/* Replace the source, but keep the last good build (bin), the downloaded
	 * libraries (lib\ext) and the logs until the new build has worked. */
	foreach(string d in Directory.GetDirectories(ClientDir)) {
	    string n = Path.GetFileName(d).ToLowerInvariant();
	    if((n != "bin") && (n != "lib"))
		Directory.Delete(d, true);
	}
	foreach(string f in Directory.GetFiles(ClientDir)) {
	    string n = Path.GetFileName(f).ToLowerInvariant();
	    if(!n.EndsWith(".log"))
		File.Delete(f);
	}
	CopyTree(tops[0], ClientDir);
	Directory.Delete(tmp, true);
	Console.WriteLine("Building (this takes a minute or two)...");
	if(!Build(java, ant)) {
	    if(built) {
		Console.WriteLine("The build failed; starting the previous version instead.");
		return;
	    }
	    throw new Exception("the build failed");
	}
	File.WriteAllText(stamp, latest);
	Console.WriteLine("Done.");
    }

    static bool Build(string java, string ant) {
	ProcessStartInfo psi = new ProcessStartInfo("cmd.exe", "/c \"\"" + ant + "\"\"");
	psi.WorkingDirectory = ClientDir;
	psi.UseShellExecute = false;
	psi.EnvironmentVariables["JAVA_HOME"] = java;
	psi.EnvironmentVariables["PATH"] = Path.Combine(java, "bin") + ";" + psi.EnvironmentVariables["PATH"];
	psi.EnvironmentVariables.Remove("ANT_HOME");
	using(Process p = Process.Start(psi)) {
	    p.WaitForExit();
	    return (p.ExitCode == 0) && File.Exists(Built());
	}
    }

    static void Launch(string java) {
	string bin = Path.Combine(ClientDir, "bin");
	string run = Path.Combine(bin, "hafen-run.jar");
	/* Run a copy, so a later update never replaces the jar a running game uses. */
	try {
	    File.Copy(Built(), run, true);
	} catch(IOException) {
	    Console.WriteLine("(The game seems to be running already; starting another copy of the current version.)");
	}
	string javaw = Path.Combine(java, "bin", "javaw.exe");
	string cmd = "/c \"\"" + javaw + "\" -Xmx2g -Dsun.java2d.uiScale.enabled=false -jar bin\\hafen-run.jar >client.log 2>client-error.log\"";
	ProcessStartInfo psi = new ProcessStartInfo("cmd.exe", cmd);
	psi.WorkingDirectory = ClientDir;
	psi.UseShellExecute = false;
	psi.CreateNoWindow = true;
	Process.Start(psi);
	Console.WriteLine("Starting the game.");
    }

    /* Helpers */

    /**
     * TLS 1.2, plus TLS 1.3 where this Windows/.NET supports it (some
     * servers, e.g. Apache's, refuse older handshakes).
     */
    static void UseModernTls() {
	try {
	    ServicePointManager.SecurityProtocol = (SecurityProtocolType)(3072 | 12288);
	} catch(Exception) {
	    ServicePointManager.SecurityProtocol = (SecurityProtocolType)3072;
	}
    }

    /**
     * Downloads the first of urls that works, trying each twice: with .NET's
     * own downloader, then with Windows' curl.exe (Windows 10 and later),
     * which uses the system's TLS and gets through where .NET can't.
     */
    static void Download(string[] urls, string to) {
	Exception last = null;
	foreach(string url in urls) {
	    for(int attempt = 0; attempt < 2; attempt++) {
		try {
		    DownloadNet(url, to);
		    return;
		} catch(Exception e) {
		    last = e;
		    Console.WriteLine("  (" + e.Message + ")");
		}
		if(DownloadCurl(url, to))
		    return;
	    }
	}
	throw new Exception("download failed: " + ((last != null) ? last.Message : "no source worked"));
    }

    static void Download(string url, string to) {
	Download(new string[] {url}, to);
    }

    /** With Windows' own curl.exe; false if it isn't there or failed. */
    static bool DownloadCurl(string url, string to) {
	string curl = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.System), "curl.exe");
	if(!File.Exists(curl))
	    return false;
	Console.WriteLine("  Trying with curl...");
	ProcessStartInfo psi = new ProcessStartInfo(curl, "-L -f --retry 2 -o \"" + to + "\" \"" + url + "\"");
	psi.UseShellExecute = false;
	try {
	    using(Process p = Process.Start(psi)) {
		p.WaitForExit();
		return (p.ExitCode == 0) && File.Exists(to) && (new FileInfo(to).Length > 0);
	    }
	} catch(Exception) {
	    return false;
	}
    }

    static void DownloadNet(string url, string to) {
	HttpWebRequest req = (HttpWebRequest)WebRequest.Create(url);
	req.UserAgent = UserAgent;
	req.AllowAutoRedirect = true;
	req.Timeout = 60000;
	using(WebResponse rsp = req.GetResponse())
	using(Stream src = rsp.GetResponseStream())
	using(FileStream dst = File.Create(to)) {
	    long total = rsp.ContentLength, done = 0, shown = -1;
	    byte[] buf = new byte[1 << 16];
	    int n;
	    while((n = src.Read(buf, 0, buf.Length)) > 0) {
		dst.Write(buf, 0, n);
		done += n;
		long mb = done >> 20;
		if(mb != shown) {
		    shown = mb;
		    if(total > 0)
			Console.Write("\r  " + mb + " / " + (total >> 20) + " MB   ");
		    else
			Console.Write("\r  " + mb + " MB   ");
		}
	    }
	    Console.WriteLine();
	}
    }

    static void CopyTree(string from, string to) {
	Directory.CreateDirectory(to);
	foreach(string f in Directory.GetFiles(from))
	    File.Copy(f, Path.Combine(to, Path.GetFileName(f)), true);
	foreach(string d in Directory.GetDirectories(from))
	    CopyTree(d, Path.Combine(to, Path.GetFileName(d)));
    }
}
