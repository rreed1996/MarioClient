package haven.bot;

import haven.*;
import java.util.*;

/* Sounds the game plays on objects (milking, pouring...), with the object and the time, for bots and the recorder. */
public class Sounds {
    public static class Heard {
	public final String res;
	public final long gob;
	public final long at;
	Heard(String res, long gob, long at) {this.res = res; this.gob = gob; this.at = at;}
    }

    private static final Deque<Heard> recent = new ArrayDeque<>();

    /* From AudioSprite: a sound clip started on owner. */
    public static void played(Resource res, Sprite.Owner owner) {
	long id = -1;
	try {
	    Gob g = owner.context(Gob.class);
	    if(g != null)
		id = g.id;
	} catch(RuntimeException e) {
	}
	played(res.name, id);
    }

    /* A sound by name, on object gob (-1: none, e.g. one the server has the client play). */
    public static void played(String res, long gob) {
	synchronized(recent) {
	    recent.addLast(new Heard(res, gob, System.currentTimeMillis()));
	    while(recent.size() > 100)
		recent.removeFirst();
	}
    }

    /* Sounds heard at or after time t (System.currentTimeMillis), oldest first. */
    public static List<Heard> since(long t) {
	List<Heard> ret = new ArrayList<>();
	synchronized(recent) {
	    for(Heard h : recent) {
		if(h.at >= t)
		    ret.add(h);
	    }
	}
	return(ret);
    }

    /* Has a sound whose name contains name been heard since t? */
    public static boolean heard(long t, String name) {
	for(Heard h : since(t)) {
	    if(h.res.contains(name))
		return(true);
	}
	return(false);
    }
}
