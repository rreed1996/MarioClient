package haven.bot;

import haven.*;
import java.util.*;

/*
 * A large area worked in sections: the client only knows objects near the character, so each
 * section is judged from inside it. Sections are SIZE tiles square, smaller along the far edges.
 */
public class Sections {
    public static final int SIZE = 31;

    /* The sections of tiles, rows from the north, each row from the west. */
    public static List<haven.Area> split(haven.Area tiles, int size) {
	List<haven.Area> ret = new ArrayList<>();
	for(int y = tiles.ul.y; y < tiles.br.y; y += size) {
	    for(int x = tiles.ul.x; x < tiles.br.x; x += size)
		ret.add(haven.Area.corn(Coord.of(x, y), Coord.of(Math.min(x + size, tiles.br.x), Math.min(y + size, tiles.br.y))));
	}
	return(ret);
    }

    public static List<haven.Area> split(haven.Area tiles) {
	return(split(tiles, SIZE));
    }

    /* The sections in walking order: rows alternate direction, so each section is beside the last. */
    public static List<haven.Area> snake(haven.Area tiles, int size) {
	List<haven.Area> all = split(tiles, size), ret = new ArrayList<>();
	int cols = (tiles.sz().x + size - 1) / size;
	for(int r = 0; r * cols < all.size(); r++) {
	    List<haven.Area> row = new ArrayList<>(all.subList(r * cols, Math.min((r + 1) * cols, all.size())));
	    if((r % 2) == 1)
		Collections.reverse(row);
	    ret.addAll(row);
	}
	return(ret);
    }

    /*
     * Puts the character near the middle of section s of area z (travelling there first when far off),
     * so all its objects are loaded. Returns s. Within a quarter of the section from its middle counts.
     */
    public static haven.Area enter(BotContext ctx, Areas.Area z, haven.Area s) {
	return(enter(ctx, z, s, true));
    }

    /* mid false: anywhere in the section or within 2 tiles of it will do (its objects are known already). */
    public static haven.Area enter(BotContext ctx, Areas.Area z, haven.Area s, boolean mid0) {
	Coord2d mid = BotContext.tilecenter(s.ul.add(s.sz().div(2)));
	double tol = Math.max(2.0, Math.min(s.sz().x, s.sz().y) / 4.0) * MCache.tilesz.x;
	Coord2d me = ctx.mypos();
	if((me != null) && (me.dist(mid) <= tol))
	    return(s);
	if(!mid0 && (me != null) && haven.Area.corn(s.ul.sub(2, 2), s.br.add(2, 2)).contains(BotContext.tileof(me)))
	    return(s);
	if((me == null) || (me.dist(mid) > 40 * MCache.tilesz.x))
	    ctx.arrive(z);
	/* The middle may be taken by a tree: anywhere near it will do. */
	if(!ctx.walk(mid, tol))
	    ctx.note("Couldn't walk into the section at %s; judging it from where I stand", s.ul);
	ctx.sleep(800);
	return(s);
    }
}
