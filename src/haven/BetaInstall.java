package haven;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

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
 * Only for whitelisted accounts: the account logged in now, or one saved on
 * this computer's login screen, must be on the whitelist. The names are
 * kept as SHA-256 of the lowercased name, since the source is public.
 */
public class BetaInstall extends Window {
    private static final Set<String> ALLOWED = new HashSet<>(Arrays.asList(
	/* Whitelisted accounts (2026-12-17). */
	"4bdddef3e1db8a2963e1751de2c9f1e6bf69247aeb71ae3b233db2543f126800",
	"b010343ab2cae2a8adf9202d97b40c8332e5faae9939330a421d0b6486ede6f2",
	"ab670c94043b28b22e196fb0e436cc32c9848fbb1f26a3c7f360c93abea11294",
	"4b1a518024f1c62f5fbafc98c57c3397d41ee4b6ab96cafae400dabfa11b4636"
    ));
    private static BetaInstall open = null;
    private final Label status, where;

    private final UI ui0;

    private BetaInstall(UI ui) {
	super(Coord.z, "Install beta", true);
	this.ui0 = ui;
	Widget prev = add(new Label("Installs the beta version beside this one, in its own folder,"), 0, 0);
	prev = add(new Label("and starts it. This version stays as it is. The beta copy"), prev.pos("bl").adds(0, 2));
	prev = add(new Label("updates itself from beta every time it starts."), prev.pos("bl").adds(0, 2));
	int y = prev.pos("bl").adds(0, 12).y;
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

    static boolean allowed(String name) {
	return((name != null) && ALLOWED.contains(sha256(name.trim().toLowerCase(Locale.ROOT))));
    }

    static String who(UI ui) {
	try {
	    return(ui.sess.user.name);
	} catch(Exception e) {
	    return("not logged in");
	}
    }

    /* The account logged in now, or any account saved on this computer, is on the whitelist. */
    static boolean allowed(UI ui) {
	try {
	    if((ui != null) && (ui.sess != null) && allowed(ui.sess.user.name))
		return(true);
	} catch(Exception e) {
	}
	try {
	    for(String key : Utils.prefs().keys()) {
		if(key.startsWith("saved-tokens@")) {
		    for(String nm : Utils.getprefsl(key, new String[] {}))
			if(allowed(nm))
			    return(true);
		}
	    }
	} catch(Exception e) {
	}
	return(false);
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
	if(!allowed(ui0)) {
	    status.settext("Beta isn't available for this account (" + who(ui0) + ").");
	    return;
	}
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
	open = haven.bot.Fit.fit(from.ui.root.add(new BetaInstall(from.ui), Utils.getprefc("wndc-betainst", UI.scale(300, 160))));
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
