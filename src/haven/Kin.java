package haven;

/* Is a player's character on the kin list: the game puts a buddy attribute on kin, holding its kin record (b). */
public class Kin {
    public static boolean kin(Gob g) {
	java.util.List<GAttrib> l;
	try {
	    l = new java.util.ArrayList<>(g.attr.values());
	} catch(java.util.ConcurrentModificationException e) {
	    return(false);
	}
	for(GAttrib a : l) {
	    if((a == null) || !a.getClass().getSimpleName().equals("Buddy"))
		continue;
	    try {
		java.lang.reflect.Field f = a.getClass().getField("b");
		return(f.get(a) != null);
	    } catch(ReflectiveOperationException | RuntimeException e) {
		return(true);
	    }
	}
	return(false);
    }
}
