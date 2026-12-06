package haven.bot;

import java.util.*;

/*
 * How long a job spent in each kind of action. Shared actions open a span
 * with begin(); time inside a nested span counts for the inner one only.
 * BotManager starts the count with a job and logs report() when it ends.
 */
public class Timing {
    private static class Acc {
	int n;
	long ms;
    }

    public static class Span implements AutoCloseable {
	final String name;
	final long start = System.currentTimeMillis();
	long inner = 0;

	Span(String name) {this.name = name;}

	public void close() {
	    end(this);
	}
    }

    private static final Map<String, Acc> accs = new HashMap<>();
    private static final ThreadLocal<ArrayDeque<Span>> open = ThreadLocal.withInitial(ArrayDeque::new);
    private static long started = 0;

    /* A job starts. */
    public static synchronized void start() {
	accs.clear();
	open.get().clear();
	started = System.currentTimeMillis();
    }

    public static Span begin(String name) {
	Span s = new Span(name);
	open.get().push(s);
	return(s);
    }

    private static void end(Span s) {
	ArrayDeque<Span> st = open.get();
	/* Spans close in order; anything left above s was abandoned. */
	while(!st.isEmpty() && (st.peek() != s))
	    st.pop();
	if(st.isEmpty())
	    return;
	st.pop();
	long took = System.currentTimeMillis() - s.start;
	if(!st.isEmpty())
	    st.peek().inner += took;
	synchronized(Timing.class) {
	    Acc a = accs.computeIfAbsent(s.name, k -> new Acc());
	    a.n++;
	    a.ms += Math.max(0, took - s.inner);
	}
    }

    static String time(long ms) {
	long s = Math.round(ms / 1000.0);
	return((s >= 60) ? String.format("%dm%02ds", s / 60, s % 60) : (s + "s"));
    }

    /* One line: the job's length and where it went, longest first. Null for a job under 10 s. */
    public static synchronized String report() {
	long total = System.currentTimeMillis() - started;
	if((started == 0) || (total < 10000))
	    return(null);
	List<Map.Entry<String, Acc>> es = new ArrayList<>(accs.entrySet());
	es.sort((a, b) -> Long.compare(b.getValue().ms, a.getValue().ms));
	StringBuilder b = new StringBuilder("Time: " + time(total) + " in all");
	long sum = 0;
	for(Map.Entry<String, Acc> e : es) {
	    sum += e.getValue().ms;
	    if(e.getValue().ms < 1000)
		continue;
	    b.append("; ").append(e.getKey()).append(' ').append(time(e.getValue().ms)).append(" (").append(e.getValue().n).append("x)");
	}
	if(total - sum >= 1000)
	    b.append("; everything else ").append(time(total - sum));
	return(b.toString());
    }
}
