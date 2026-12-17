package haven;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;

/*
 * Options > Custom settings > Interface > Install beta: behind a password,
 * sets up a second copy of the client that follows the beta branch, beside
 * this one, and starts it. This copy is left as it is.
 *
 * The beta copy is an installer copy: MarioClient.exe (from this client's
 * installer\ folder) with branch.txt saying "beta" beside it. The installer
 * downloads, builds and starts the beta branch, and on every later start
 * updates it from beta. It uses this copy's Java and Ant when it is in the
 * installer's folder (runtime\ one level up).
 *
 *   Installer copy  ...\MarioClient\client       -> ...\MarioClient\beta\
 *   Git checkout    C:\MarioClient                -> C:\MarioClient-beta\
 *
 * The password is kept only as its SHA-256, since the source is public.
 */
public class BetaInstall extends Window {
    private static final String PWHASH = "eb37da6ddcc5eb6ebffa7f3b3f8cd1a6a0f3f4d2c6c3e0a3e3a63b0a0e1a6bd5";
    private static BetaInstall open = null;
    private final TextEntry pass;
    private final Label status, where;

    private BetaInstall() {
	super(Coord.z, "Install beta", true);
	Widget prev = add(new Label("Installs the beta version beside this one, in its own folder,"), 0, 0);
	prev = add(new Label("and starts it. This version stays as it is. The beta copy"), prev.pos("bl").adds(0, 2));
	prev = add(new Label("updates itself from beta every time it starts."), prev.pos("bl").adds(0, 2));
	int y = prev.pos("bl").adds(0, 12).y;
	add(new Label("Password:"), 0, y + UI.scale(3));
	pass = add(new TextEntry(UI.scale(200), "") {
		public void activate(String text) {
		    install();
		}
	    }, UI.scale(70), y);
	pass.pw = true;
	y += UI.scale(30);
	add(new Button(UI.scale(150), "Install beta", false).action(this::install), 0, y);
	y += UI.scale(32);
	status = add(new Label(installed() ? "Beta is installed here; this updates and starts it." : ""), 0, y);
	where = add(new Label(""), 0, y + UI.scale(18));
	where.setcolor(Theme.TEXTDIM);
	pack();
	resize(Coord.of(Math.max(sz.x, UI.scale(420)), sz.y));
    }

    static String sha256(String s) {
	try {
	    byte[] h = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
	    StringBuilder b = new StringBuilder();
	    for(byte x : h)
		b.append(String.format("%02x", x & 0xff));
	    return(b.toString());
	} catch(Exception e) {
	    return("");
	}
    }

    /* This client's folder: the one holding bin\ (where the running jar is). */
    static Path clientdir() {
	try {
	    Path jar = Paths.get(BetaInstall.class.getProtectionDomain().getCodeSource().getLocation().toURI());
	    Path bin = Files.isDirectory(jar) ? jar : jar.getParent();
	    return(bin.getParent().toAbsolutePath());
	} catch(Exception e) {
	    return(Paths.get(".").toAbsolutePath().normalize());
	}
    }

    /* Where the beta copy goes. */
    static Path betaroot() {
	Path dir = clientdir();
	Path par = dir.getParent();
	if(Files.exists(par.resolve("MarioClient.exe")))
	    return(par.resolve("beta"));
	return(par.resolve(dir.getFileName() + "-beta"));
    }

    static boolean installed() {
	try {
	    return(Files.exists(betaroot().resolve("client").resolve("bin").resolve("hafen.jar")));
	} catch(Exception e) {
	    return(false);
	}
    }

    private void install() {
	if(!sha256(pass.text().trim()).equals(PWHASH)) {
	    pass.settext("");
	    status.settext("Wrong password.");
	    return;
	}
	pass.settext("");
	try {
	    status.settext(setup());
	    where.settext("Next time start it with " + betaroot().resolve("MarioClient.exe"));
	} catch(Exception e) {
	    status.settext("Could not install beta: " + e.getMessage());
	}
    }

    /* Puts the installer in the beta folder and starts it in its own window. */
    static String setup() throws IOException {
	if(!System.getProperty("os.name", "").toLowerCase().contains("win"))
	    throw(new IOException("the beta installer runs on Windows only"));
	Path exe = clientdir().resolve("installer").resolve("MarioClient.exe");
	if(!Files.exists(exe))
	    throw(new IOException("this client has no installer\\MarioClient.exe"));
	Path root = betaroot();
	Files.createDirectories(root);
	Path to = root.resolve("MarioClient.exe");
	try {
	    Files.copy(exe, to, StandardCopyOption.REPLACE_EXISTING);
	} catch(IOException e) {
	    /* In use: the beta installer is running now. Keep the one there. */
	    if(!Files.exists(to))
		throw(e);
	}
	Files.write(root.resolve("branch.txt"), "beta\r\n".getBytes(StandardCharsets.US_ASCII));
	new ProcessBuilder("cmd", "/c", "start", "", "/d", root.toString(), to.toString())
	    .directory(root.toFile()).start();
	return("Beta is being set up in its own window and starts when built.");
    }

    public static void open(Widget from) {
	if((open != null) && (open.parent != null)) {
	    open.raise();
	    return;
	}
	open = haven.bot.Fit.fit(from.ui.root.add(new BetaInstall(), Utils.getprefc("wndc-betainst", UI.scale(300, 160))));
    }

    public void wdgmsg(Widget sender, String msg, Object... args) {
	if((sender == this) && (msg == "close")) {
	    Utils.setprefc("wndc-betainst", this.c);
	    reqdestroy();
	    open = null;
	    return;
	}
	super.wdgmsg(sender, msg, args);
    }
}
