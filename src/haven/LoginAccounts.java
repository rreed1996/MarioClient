package haven;

import java.util.*;

/* Login screen column at the left edge: one button per account with a saved login token.
 * A click logs that account in, the x beside it forgets the account. Eight rows show, more scroll. */
public class LoginAccounts extends Widget {
    static final int ROWS = 8;
    static final int W = UI.scale(180), XW = UI.scale(26), GAP = UI.scale(4);
    final LoginScreen scr;
    final Widget view;
    final Scrollbar sb;
    final int rh;
    final List<Widget> rows = new ArrayList<>();
    List<String> names = Collections.emptyList();
    double since = 0;

    public static void attach(LoginScreen scr) {
	if((scr.parent == null) || !(scr.login instanceof LoginScreen.Credbox))
	    return;
	scr.parent.add(new LoginAccounts(scr));
    }

    LoginAccounts(LoginScreen scr) {
	super(Coord.z);
	this.scr = scr;
	Widget title = add(new Label("Accounts", LoginScreen.textfs), 0, 0);
	rh = new Button(W, "x").sz.y + GAP;
	int top = title.sz.y + GAP;
	view = add(new Widget(new Coord(W + GAP + XW, rh * ROWS)) {
		public boolean mousewheel(MouseWheelEvent ev) {
		    sb.ch(ev.a);
		    return(true);
		}
	    }, 0, top);
	sb = add(new Scrollbar(rh * ROWS - GAP, 0, 0) {
		public void changed() {place();}
	    }, view.sz.x + GAP, top);
	resize(new Coord(sb.c.x + sb.sz.x, top + view.sz.y));
	refresh();
    }

    List<String> saved() {
	return(Utils.getprefsl("saved-tokens@" + scr.confname, new String[] {}));
    }

    void refresh() {
	names = saved();
	for(Widget r : rows)
	    r.destroy();
	rows.clear();
	for(String nm : names) {
	    Widget row = view.add(new Widget(new Coord(view.sz.x, rh - GAP)));
	    row.add(new Button(W, nm, () -> login(nm)), 0, 0);
	    row.add(new Button(XW, "x", () -> forget(nm)), W + GAP, 0).settip("Forget " + nm);
	    rows.add(row);
	}
	sb.max = Math.max(0, names.size() - ROWS);
	sb.val = Utils.clip(sb.val, 0, sb.max);
	sb.show(sb.max > 0);
	place();
    }

    void place() {
	for(int i = 0; i < rows.size(); i++)
	    rows.get(i).c = Coord.of(0, (i - sb.val) * rh);
    }

    void login(String nm) {
	byte[] token = Bootstrap.gettoken(nm, scr.confname);
	if(token == null) {
	    refresh();
	    return;
	}
	scr.wdgmsg("login", new AuthClient.TokenCred(nm, token), false);
    }

    void forget(String nm) {
	Bootstrap.settoken(nm, scr.confname, null);
	LoginScreen.Credbox box = (LoginScreen.Credbox)scr.login;
	if(box.user.text().equals(nm))
	    box.user.settext2(nm);
	refresh();
    }

    public void presize() {
	c = Coord.of(UI.scale(16), (parent.sz.y - sz.y) / 2);
    }

    protected void added() {
	presize();
    }

    public void tick(double dt) {
	super.tick(dt);
	if(scr.parent == null) {
	    destroy();
	    return;
	}
	show(scr.login.visible() && !names.isEmpty());
	if((since += dt) > 0.5) {
	    since = 0;
	    if(!saved().equals(names))
		refresh();
	}
    }
}
