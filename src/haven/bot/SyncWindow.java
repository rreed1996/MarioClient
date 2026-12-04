package haven.bot;

import haven.*;

/**
 * Shared setup (owner: the same setup on every computer): this computer's
 * connection to the owner's Supabase database. The URL and secret key are
 * entered by the owner and kept only in ~/.haven-bot/sync.properties on
 * this computer; the profile names this kind of computer ("Desktop",
 * "Laptop") for options that differ between them. Opened from Options >
 * Custom settings.
 */
public class SyncWindow extends Window {
    private static SyncWindow open = null;
    private final TextEntry url, secret, profile;
    private final Label status;

    private SyncWindow() {
	super(Coord.z, "Shared setup", true);
	java.util.Properties p = Sync.settings();
	int w = UI.scale(340), lw = UI.scale(80);
	Widget prev = add(new Label("Areas, routes, lists, scenarios and options, the same on every"), 0, 0);
	prev = add(new Label("computer, through your Supabase database. Changes made on"), prev.pos("bl").adds(0, 2));
	prev = add(new Label("another computer arrive when the client starts."), prev.pos("bl").adds(0, 2));
	int y = prev.pos("bl").adds(0, 12).y;
	add(new Label("Project URL:"), 0, y + UI.scale(3));
	url = add(new TextEntry(w - lw, p.getProperty("url", "")), lw, y);
	y += UI.scale(26);
	add(new Label("Secret key:"), 0, y + UI.scale(3));
	secret = add(new TextEntry(w - lw, ""), lw, y);
	secret.pw = true;
	y += UI.scale(26);
	add(new Label("Profile:"), 0, y + UI.scale(3));
	profile = add(new TextEntry(UI.scale(140), p.getProperty("profile", "")), lw, y);
	add(new Label("e.g. Desktop, Laptop"), lw + UI.scale(148), y + UI.scale(3)).setcolor(Theme.TEXTDIM);
	y += UI.scale(24);
	Label kn = add(new Label(p.getProperty("secret", "").isEmpty() ? "Paste the sb_secret_ key; it stays on this computer."
				  : "A secret key is saved; leave it empty to keep it."), lw, y);
	kn.setcolor(Theme.TEXTDIM);
	y += UI.scale(18);
	Label pn = add(new Label("Window places, HUD and display options follow the profile."), lw, y);
	pn.setcolor(Theme.TEXTDIM);
	y += UI.scale(24);
	add(new Button(UI.scale(150), "Connect and sync now", false).action(this::connect), 0, y);
	y += UI.scale(32);
	status = add(new Label("Status: " + Sync.status()), 0, y);
	pack();
    }

    private void connect() {
	if(url.text().trim().isEmpty() || profile.text().trim().isEmpty()) {
	    status.settext("Fill in the project URL and a profile name.");
	    return;
	}
	if(!url.text().trim().startsWith("https://")) {
	    status.settext("The project URL starts with https:// (e.g. https://abcd.supabase.co).");
	    return;
	}
	Sync.setup(url.text(), secret.text(), profile.text());
	secret.settext("");
	status.settext("Syncing...");
	new HackThread(() -> {
		String r = Sync.now();
		status.settext(r.length() > 70 ? r.substring(0, 70) + "..." : r);
	    }, "Sync now").start();
    }

    public void tick(double dt) {
	super.tick(dt);
	if(status.text.text.startsWith("Status: ") && !status.text.text.equals("Status: " + Sync.status()))
	    status.settext("Status: " + Sync.status());
    }

    /** Opens the window (in the game or at the login screen), or brings it to the front. */
    public static void open(Widget from) {
	if((open != null) && (open.parent != null)) {
	    open.raise();
	    return;
	}
	open = from.ui.root.add(new SyncWindow(), Utils.getprefc("wndc-sync", UI.scale(300, 160)));
    }

    public void wdgmsg(Widget sender, String msg, Object... args) {
	if((sender == this) && (msg == "close")) {
	    Utils.setprefc("wndc-sync", this.c);
	    reqdestroy();
	    open = null;
	    return;
	}
	if((sender instanceof TextEntry) && (msg == "activate")) {
	    connect();
	    return;
	}
	super.wdgmsg(sender, msg, args);
    }
}
