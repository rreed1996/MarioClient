package haven.bot;

import java.util.*;

/*
 * Where cupboards go on one floor (owner, 2026-12-18): as many as fit, while the tiles that must
 * stay free (in front of doors and stairs, the cellar door) are joined by walkable floor and every
 * cupboard has a free, reachable tile on one of its four sides.
 *
 * The floor is a grid of cells: FLOOR can take a cupboard, KEEP must stay free, FIXED holds a
 * cupboard or sign already (it needs a free side too), WALL is anything else. The answer is the set
 * of free cells (the walkways); every FLOOR cell beside a free cell gets a cupboard. Found by a
 * search that grows and shrinks the walkways from several regular starts (aisles every third row or
 * column) and keeps the best; not proven best, but it matches the best known layouts for the rooms tried.
 */
public class CupboardLayout {
    public static final int WALL = 0, FLOOR = 1, KEEP = 2, FIXED = 3;

    public final int w, h;
    public final int[] cell;
    /* The answer: free[i] a walkway; cup[i] a new cupboard. */
    public boolean[] free, cup;
    public int count;

    private final int[][] nb;
    private final Random rnd;

    public CupboardLayout(int w, int h, int[] cell, long seed) {
	this.w = w; this.h = h; this.cell = cell;
	this.rnd = new Random(seed);
	nb = new int[w * h][];
	for(int i = 0; i < w * h; i++) {
	    int x = i % w, y = i / w;
	    List<Integer> l = new ArrayList<>();
	    if(x > 0) l.add(i - 1);
	    if(x < w - 1) l.add(i + 1);
	    if(y > 0) l.add(i - w);
	    if(y < h - 1) l.add(i + w);
	    nb[i] = new int[l.size()];
	    for(int k = 0; k < l.size(); k++) nb[i][k] = l.get(k);
	}
    }

    private boolean canfree(int i) {return((cell[i] == FLOOR) || (cell[i] == KEEP));}

    /* Cupboards a walkway set gives, less a heavy price for each cupboard already there that it leaves without a free side. */
    private int score(boolean[] f) {
	int s = 0;
	for(int i = 0; i < f.length; i++) {
	    if(f[i] || ((cell[i] != FLOOR) && (cell[i] != FIXED)))
		continue;
	    boolean adj = false;
	    for(int n : nb[i]) {
		if(f[n]) {adj = true; break;}
	    }
	    if(cell[i] == FLOOR)
		s += adj ? 1 : 0;
	    else if(!adj)
		s -= 50;
	}
	return(s);
    }

    /* Are all free cells joined, and every KEEP cell free? */
    private boolean valid(boolean[] f) {
	int start = -1, n = 0;
	for(int i = 0; i < f.length; i++) {
	    if(cell[i] == KEEP) {
		if(!f[i]) return(false);
	    }
	    if(f[i]) {
		n++;
		if(start < 0) start = i;
	    }
	}
	if(start < 0)
	    return(false);
	boolean[] seen = new boolean[f.length];
	int[] st = new int[f.length];
	int sp = 0, got = 1;
	st[sp++] = start;
	seen[start] = true;
	while(sp > 0) {
	    int i = st[--sp];
	    for(int m : nb[i]) {
		if(f[m] && !seen[m]) {
		    seen[m] = true;
		    got++;
		    st[sp++] = m;
		}
	    }
	}
	return(got == n);
    }

    /* Joins the free cells of f into one piece through the fewest extra cells, starting from the first KEEP cell. */
    private void join(boolean[] f) {
	int root = -1;
	for(int i = 0; i < f.length; i++) {
	    if(cell[i] == KEEP) {
		f[i] = true;
		if(root < 0) root = i;
	    }
	}
	if(root < 0) {
	    for(int i = 0; (i < f.length) && (root < 0); i++) {
		if(f[i]) root = i;
	    }
	}
	if(root < 0) {
	    for(int i = 0; (i < f.length) && (root < 0); i++) {
		if(canfree(i)) {f[i] = true; root = i;}
	    }
	}
	if(root < 0)
	    return;
	while(true) {
	    /* The piece holding the root; then the nearest free cell outside it, by a walk over cells that can be freed. */
	    int[] dist = new int[f.length], prev = new int[f.length];
	    Arrays.fill(dist, -1);
	    ArrayDeque<Integer> q = new ArrayDeque<>();
	    boolean[] in = new boolean[f.length];
	    q.add(root);
	    in[root] = true;
	    List<Integer> piece = new ArrayList<>();
	    while(!q.isEmpty()) {
		int i = q.poll();
		piece.add(i);
		for(int m : nb[i]) {
		    if(f[m] && !in[m]) {in[m] = true; q.add(m);}
		}
	    }
	    for(int i : piece) {dist[i] = 0; prev[i] = -1; q.add(i);}
	    int hit = -1;
	    while(!q.isEmpty() && (hit < 0)) {
		int i = q.poll();
		for(int m : nb[i]) {
		    if((dist[m] >= 0) || !canfree(m))
			continue;
		    dist[m] = dist[i] + 1;
		    prev[m] = i;
		    if(f[m] && !in[m]) {hit = m; break;}
		    q.add(m);
		}
	    }
	    if(hit < 0) {
		/* Free cells that can't be reached are given up. */
		for(int i = 0; i < f.length; i++) {
		    if(f[i] && !in[i]) f[i] = false;
		}
		return;
	    }
	    for(int i = hit; (i >= 0) && !in[i]; i = prev[i])
		f[i] = true;
	}
    }

    private boolean[] improve(boolean[] f0, int iters) {
	boolean[] f = f0.clone(), best = f0.clone();
	int cur = score(f), bs = cur;
	List<Integer> cand = new ArrayList<>();
	for(int i = 0; i < f.length; i++) {
	    if(canfree(i) && (cell[i] != KEEP)) cand.add(i);
	}
	if(cand.isEmpty())
	    return(best);
	double t0 = 1.2;
	for(int it = 0; it < iters; it++) {
	    double temp = t0 * (1.0 - ((double)it / iters)) + 0.05;
	    int i = cand.get(rnd.nextInt(cand.size()));
	    int j = -1;
	    /* Half the moves flip one cell; the others move a walkway cell to another place. */
	    if(rnd.nextBoolean()) {
		j = cand.get(rnd.nextInt(cand.size()));
		if((j == i) || (f[i] == f[j])) j = -1;
	    }
	    f[i] = !f[i];
	    if(j >= 0) f[j] = !f[j];
	    boolean ok = valid(f);
	    int ns = ok ? score(f) : Integer.MIN_VALUE;
	    if(ok && ((ns >= cur) || (rnd.nextDouble() < Math.exp((ns - cur) / temp)))) {
		cur = ns;
		if(cur > bs) {bs = cur; best = f.clone();}
	    } else {
		f[i] = !f[i];
		if(j >= 0) f[j] = !f[j];
	    }
	}
	return(best);
    }

    /* Finds the layout: iters search steps from each start. */
    public CupboardLayout solve(int iters) {
	List<boolean[]> starts = new ArrayList<>();
	/* Aisles every third row or column, at each of the three shifts, joined by one cross aisle at either end. */
	for(int dir = 0; dir < 2; dir++) {
	    for(int sh = 0; sh < 3; sh++) {
		for(int cross = 0; cross < 2; cross++) {
		    boolean[] f = new boolean[w * h];
		    for(int i = 0; i < w * h; i++) {
			int x = i % w, y = i / w;
			int a = (dir == 0) ? y : x, b = (dir == 0) ? x : y, bl = (dir == 0) ? w : h;
			boolean aisle = (a % 3) == sh;
			boolean cr = (cross == 0) ? (b == 1 % bl) : (b == Math.max(0, bl - 2));
			f[i] = canfree(i) && (aisle || cr);
		    }
		    join(f);
		    starts.add(f);
		}
	    }
	}
	/* And from everything free. */
	boolean[] all = new boolean[w * h];
	for(int i = 0; i < w * h; i++) all[i] = canfree(i);
	join(all);
	starts.add(all);
	boolean[] best = null;
	int bs = Integer.MIN_VALUE;
	for(boolean[] s : starts) {
	    if(!valid(s))
		continue;
	    boolean[] r = improve(s, iters);
	    int sc = score(r);
	    if(sc > bs) {bs = sc; best = r;}
	}
	if(best == null) {
	    best = new boolean[w * h];
	    bs = 0;
	}
	free = best;
	cup = new boolean[w * h];
	count = 0;
	for(int i = 0; i < w * h; i++) {
	    if(free[i] || (cell[i] != FLOOR))
		continue;
	    for(int n : nb[i]) {
		if(free[n]) {cup[i] = true; count++; break;}
	    }
	}
	return(this);
    }

    /* A free cell beside cell i (the side a cupboard there is reached from), or -1. */
    public int access(int i) {
	for(int n : nb[i]) {
	    if(free[n]) return(n);
	}
	return(-1);
    }

    /* The layout as lines of text: C new cupboard, c one already there, . walkway, X kept free, # not floor, blank left empty. */
    public List<String> lines() {
	List<String> ret = new ArrayList<>();
	for(int y = 0; y < h; y++) {
	    StringBuilder sb = new StringBuilder();
	    for(int x = 0; x < w; x++) {
		int i = (y * w) + x;
		char ch = (cell[i] == WALL) ? '#' : (cell[i] == FIXED) ? 'c' : (cell[i] == KEEP) ? 'X' : cup[i] ? 'C' : free[i] ? '.' : '_';
		sb.append(ch).append(' ');
	    }
	    ret.add(sb.toString().trim());
	}
	return(ret);
    }
}
