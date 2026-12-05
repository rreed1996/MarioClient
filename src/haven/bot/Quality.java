package haven.bot;

import haven.*;
import java.lang.reflect.*;
import java.util.*;

/**
 * Reads item quality.
 *
 * The quality tooltip is defined in a server-sent resource (ui/tt/q/...),
 * so its class is not part of the client source. It is found by class
 * name and its numeric "q" field is read reflectively, which is how most
 * custom clients do it. For containers (e.g. a bucket of water), the
 * quality of the contents is used when the container has none itself.
 */
public class Quality {
    public static double of(GItem item) {
	double q;
	try {
	    q = find(item.info());
	} catch(Loading l) {
	    q = -1;
	} catch(RuntimeException e) {
	    q = -1;
	}
	if(q < 0)
	    q = stack(item);
	return(q);
    }

    /**
     * A stack's quality (owner: stacked items, e.g. onions, show none of
     * their own): the average of the items in it whose quality is known, or
     * -1 if it isn't a stack or none is known yet.
     */
    public static double stack(GItem item) {
	Widget c = item.contents;
	if(c == null)
	    return(-1);
	double sum = 0;
	int n = 0;
	for(Widget ch = c.child; ch != null; ch = ch.next) {
	    if(!(ch instanceof GItem) || (ch == item))
		continue;
	    double q;
	    try {
		q = find(((GItem)ch).info());
	    } catch(Loading l) {
		continue;
	    } catch(RuntimeException e) {
		continue;
	    }
	    if(q >= 0) {
		sum += q;
		n++;
	    }
	}
	return((n > 0) ? (sum / n) : -1);
    }

    /**
     * {quality, 1 if it is the contents' quality (the item has none of its
     * own, e.g. a bucket of water) else 0}; quality -1 if unknown.
     */
    public static double[] withsource(List<ItemInfo> info) {
	try {
	    for(ItemInfo ii : info) {
		if(!(ii instanceof ItemInfo.Contents) && ii.getClass().getSimpleName().contains(GameFacts.s("info.quality"))) {
		    double q = field(ii, "q");
		    if(q >= 0)
			return(new double[] {q, 0});
		}
	    }
	    return(new double[] {find(info), 1});
	} catch(RuntimeException e) {
	    return(new double[] {-1, 0});
	}
    }

    static double find(List<ItemInfo> info) {
	double contents = -1;
	for(ItemInfo ii : info) {
	    if(ii instanceof ItemInfo.Contents) {
		contents = find(((ItemInfo.Contents)ii).sub);
		continue;
	    }
	    if(ii.getClass().getSimpleName().contains(GameFacts.s("info.quality"))) {
		double q = field(ii, "q");
		if(q >= 0)
		    return(q);
	    }
	}
	return(contents);
    }

    private static double field(Object o, String name) {
	for(Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
	    try {
		Field f = c.getDeclaredField(name);
		f.setAccessible(true);
		return(((Number)f.get(o)).doubleValue());
	    } catch(NoSuchFieldException e) {
	    } catch(IllegalAccessException | ClassCastException e) {
		return(-1);
	    }
	}
	return(-1);
    }
}
