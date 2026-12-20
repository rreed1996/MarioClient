package haven.bot;

import haven.*;
import java.util.*;

/*
 * Laying stone paving: the Lay Stone Paving action and a rectangle selected on the map; the game walks
 * the character over it and lays one stone a tile. Role "paving" marks the ground to pave.
 */
public class Paving {
    public static final String ROLE = "paving";

    /* The stone chosen in a Paving area's role settings ("paving:granite"), or "" when none is. */
    public static String stoneof(Areas.Area a) {
	return(stoneof(a, ROLE));
    }

    /* The stone set on role's settings of a (Paving, Stone digging), or "". */
    public static String stoneof(Areas.Area a, String role) {
	for(String s : a.specs) {
	    int c = s.indexOf(':');
	    if((c > 0) && s.substring(0, c).equalsIgnoreCase(role))
		return(s.substring(c + 1).trim().toLowerCase());
	}
	return("");
    }

    /*
     * Order requests for the Scheduler: item TAB amount TAB why, one a line. It turns them into orders.
     * A request that names a job (run TAB character TAB job after why) has that job started again once
     * every order asked for with the same character and job is done.
     */
    public static final String ORDERREQ = "orderreq.txt";

    public static void requestorder(String item, int amount, String why) {
	requestorder(item, amount, why, null, null);
    }

    public static void requestorder(String item, int amount, String why, String chr, String job) {
	try {
	    java.nio.file.Path f = Store.dir().resolve(ORDERREQ);
	    String ln = item + "\t" + amount + "\t" + clean(why);
	    if((job != null) && !job.trim().isEmpty())
		ln += "\t" + clean(Notify.RUN) + "\t" + clean((chr == null) ? "" : chr) + "\t" + clean(job.trim());
	    ln += "\n";
	    java.nio.file.Files.write(f, ln.getBytes(java.nio.charset.StandardCharsets.UTF_8),
				      java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
	} catch(java.io.IOException e) {
	    throw(new RuntimeException(e));
	}
    }

    private static String clean(String s) {
	return(s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' '));
    }

    /* The tile a kind of stone paves to, as learned in an earlier run, or null. */
    public static String learned(String kind) {
	String s = Utils.getpref("mc-pave-tile-" + kind, "");
	return(s.isEmpty() ? null : s);
    }

    public static void learn(String kind, String tile) {
	Utils.setpref("mc-pave-tile-" + kind, tile);
    }

    /* Is tile (a tile resource name) paved with stone kind? Learned name first, else the paving folder and the kind. */
    public static boolean paved(String tile, String kind) {
	if(tile == null)
	    return(false);
	String l = learned(kind);
	if(l != null)
	    return(tile.equals(l));
	return(tile.startsWith(GameFacts.s("dir.paving")) && Inv.shortname(tile).equalsIgnoreCase(kind));
    }

    /*
     * The next rectangle of tiles to pave: from the first tile to do (row by row from the north-west), as
     * far east as tiles to do go, then as far south as whole rows of those columns are to do. At most max
     * tiles a side and most tiles in all. todo is within's width wide, row by row. Null when nothing is left to do.
     */
    public static haven.Area nextrect(boolean[] todo, haven.Area within, int max) {
	return(nextrect(todo, within, max, Integer.MAX_VALUE));
    }

    public static haven.Area nextrect(boolean[] todo, haven.Area within, int max, int most) {
	most = Math.max(1, most);
	int w = within.sz().x, h = within.sz().y;
	for(int y = 0; y < h; y++) {
	    for(int x = 0; x < w; x++) {
		if(!todo[(y * w) + x])
		    continue;
		int x1 = x + 1;
		while((x1 < w) && (x1 - x < max) && (x1 - x < most) && todo[(y * w) + x1])
		    x1++;
		int y1 = y + 1;
		grow: while((y1 < h) && (y1 - y < max) && ((x1 - x) * (y1 + 1 - y) <= most)) {
		    for(int i = x; i < x1; i++) {
			if(!todo[(y1 * w) + i])
			    break grow;
		    }
		    y1++;
		}
		return(haven.Area.corn(within.ul.add(x, y), within.ul.add(x1, y1)));
	    }
	}
	return(null);
    }

    /*
     * Stone kinds to choose from: those named under Take in any area (where the job fetches), those
     * known to go into stone piles, and the pile group fact. Short names, sorted.
     */
    public static List<String> stonenames(Iterable<Areas.Area> areas) {
	String pile = GameFacts.s("obj.stonepile");
	String grp = Inv.shortname(pile);
	Set<String> ret = new TreeSet<>();
	for(String s : GameFacts.list("pilegroup." + grp))
	    if(!s.trim().isEmpty()) ret.add(s.trim().toLowerCase());
	for(String it : FullLooks.itemsin(pile))
	    ret.add(Inv.shortname(it).toLowerCase());
	if(areas != null) {
	    for(Areas.Area a : areas) {
		for(String e : a.take) {
		    String p = Areas.itempat(e);
		    if(!Areas.isgroup(e) && !p.isEmpty() && Areas.inpilegroup(grp, p))
			ret.add(Inv.shortname(p).toLowerCase());
		}
	    }
	}
	return(new ArrayList<>(ret));
    }

    /* How an inventory item is offered in a stone menu, to be added as a stone. */
    public static final String ADD = "+ add ", ADDEND = " (from inventory)";

    /*
     * Items carried that aren't known stones and aren't known to go into another kind of pile: offered as
     * "+ add kyanite (from inventory)" in the stone menus. Picking one teaches it as a stone (addstone).
     */
    public static List<String> inventoryoffers(GameUI gui, List<String> known) {
	Set<String> ret = new TreeSet<>();
	if((gui == null) || (gui.maininv == null))
	    return(new ArrayList<>());
	String pile = GameFacts.s("obj.stonepile");
	for(Widget w = gui.maininv.child; w != null; w = w.next) {
	    if(!(w instanceof WItem))
		continue;
	    String res = BotContext.itemname((WItem)w);
	    if(res == null)
		continue;
	    String sh = Inv.shortname(res).toLowerCase();
	    String pr = FullLooks.pileres(res);
	    if(known.contains(sh) || ((pr != null) && !pr.equals(pile)))
		continue;
	    ret.add(ADD + sh + ADDEND);
	}
	return(new ArrayList<>(ret));
    }

    /* The menu entry that opens the list of stones to forget. */
    public static final String REMOVE = "- remove a stone added by mistake";

    /* Stones learned (added from the inventory or stockpiled), not the seeded ones: those can be forgotten. */
    public static List<String> learnedstones() {
	String pile = GameFacts.s("obj.stonepile");
	Set<String> seeded = new HashSet<>();
	for(String s : GameFacts.list("pilegroup." + Inv.shortname(pile)))
	    seeded.add(s.trim().toLowerCase());
	Set<String> ret = new TreeSet<>();
	for(String it : FullLooks.itemsin(pile)) {
	    String sh = Inv.shortname(it).toLowerCase();
	    if(!seeded.contains(sh))
		ret.add(sh);
	}
	return(new ArrayList<>(ret));
    }

    /* Forgets a learned stone; a bot storing it into a stone pile teaches it again. */
    public static void forgetstone(String sh) {
	FullLooks.forgetpile(sh);
    }

    /* A menu pick: the stone's name, teaching it as a stone first when it was an inventory offer. */
    public static String picked(GameUI gui, String pick) {
	if(!pick.startsWith(ADD) || !pick.endsWith(ADDEND))
	    return(pick);
	String sh = pick.substring(ADD.length(), pick.length() - ADDEND.length());
	if((gui != null) && (gui.maininv != null)) {
	    for(Widget w = gui.maininv.child; w != null; w = w.next) {
		String res = (w instanceof WItem) ? BotContext.itemname((WItem)w) : null;
		if((res != null) && Inv.shortname(res).equalsIgnoreCase(sh)) {
		    FullLooks.learnpile(res, GameFacts.s("obj.stonepile"));
		    break;
		}
	    }
	}
	return(sh);
    }

    /* Starts laying stone paving over tiles t (br exclusive). */
    public static void lay(BotContext ctx, haven.Area t) {
	ctx.touch();
	/* A plain Object[]: a copy of split's String[] would refuse the 0. */
	String[] act = GameFacts.s("act.pave").split(",");
	Object[] args = new Object[act.length + 1];
	System.arraycopy(act, 0, args, 0, act.length);
	args[act.length] = 0;
	synchronized(ctx.ui) {ctx.gui.wdgmsg("act", args);}
	ctx.sleep(500);
	synchronized(ctx.ui) {ctx.gui.map.wdgmsg("sel", t.ul, t.br.sub(1, 1), 0);}
    }
}
