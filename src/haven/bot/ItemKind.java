package haven.bot;

import haven.*;
import java.util.*;

/*
 * Item names that tell kinds apart. The game sends every meat as one item (gfx/invobjs/meat) with the
 * resources its picture is made of (meat-horse, meat-raw) in its data. Its name here has them all:
 * "gfx/invobjs/meat-horse-raw". The plain name, in a list, stands for every kind.
 */
public class ItemKind {
    private static volatile Object[] fact = {null, null};

    /* The fact's list, split again only when it changed: names are asked for all the time. */
    @SuppressWarnings("unchecked")
    private static List<String> layered() {
	Object[] f = fact;
	String now = GameFacts.s("item.layered");
	if(!now.equals(f[0]))
	    fact = f = new Object[] {now, GameFacts.list("item.layered")};
	return((List<String>)f[1]);
    }

    /* The plain name of an item made of layers that name belongs to ("gfx/invobjs/meat"), or null. */
    public static String base(String name) {
	if(name == null)
	    return(null);
	for(String b : layered()) {
	    if(name.equals(b) || name.startsWith(b + "-"))
		return(b);
	}
	return(null);
    }

    /* The plain name: any kind of it. */
    public static boolean any(String name) {return((name != null) && name.equals(base(name)));}

    /* One kind ("gfx/invobjs/meat-horse-raw"), not a group ("gfx/invobjs/meat-horse-"). No such resource exists. */
    public static boolean kind(String name) {
	String b = base(name);
	return((b != null) && !name.equals(b) && !name.endsWith("-"));
    }

    /* Would the game take a and b for the same item? */
    public static boolean sameitem(String a, String b) {
	if((a == null) || (b == null))
	    return(false);
	return(a.equals(b) || ((base(a) != null) && base(a).equals(base(b))));
    }

    /* Is name in names, by itself or as its plain name? */
    public static boolean in(Collection<String> names, String name) {
	return(names.contains(name) || (kind(name) && names.contains(base(name))));
    }

    /* The last name worked out for an item, with the data it came from. */
    private static final Map<GItem, Object[]> cache = new WeakHashMap<>();

    /* The item's name. Throws Loading until it is known. */
    public static String of(GItem it) {
	String res = it.resource().name;
	if(!any(res))
	    return(res);
	MessageBuf sdt = it.sdt;
	synchronized(cache) {
	    Object[] c = cache.get(it);
	    if((c != null) && (c[0] == sdt))
		return((String)c[1]);
	}
	List<String> layers = new ArrayList<>();
	if(sdt != null) {
	    MessageBuf m = sdt.clone();
	    while(m.rem() >= 2)
		layers.add(it.ui.sess.getres(m.uint16()).get().name);
	}
	String ret = name(res, layers);
	synchronized(cache) {cache.put(it, new Object[] {sdt, ret});}
	return(ret);
    }

    /* The name of an item given by its resource and data (a recipe's ingredient), as of(GItem). Throws Loading until it is known. */
    public static String of(String res, MessageBuf sdt, Session sess) {
	if(!any(res) || (sdt == null) || (sess == null))
	    return(res);
	List<String> layers = new ArrayList<>();
	MessageBuf m = sdt.clone();
	while(m.rem() >= 2)
	    layers.add(sess.getres(m.uint16()).get().name);
	return(name(res, layers));
    }

    /* The plain name with what each layer adds to it, in the game's order. */
    static String name(String res, List<String> layers) {
	StringBuilder sb = new StringBuilder(res);
	String pre = Inv.shortname(res) + "-";
	for(String l : layers) {
	    String s = Inv.shortname(l);
	    sb.append('-').append(s.startsWith(pre) ? s.substring(pre.length()) : s);
	}
	return(sb.toString());
    }
}
