package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/*
 * scenario id=N   (or name=NAME)
 * Runs a saved scenario; fails if a step failed.
 */
public class ScenarioBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	Scenarios all = Scenarios.get();
	Scenarios.Scenario sc = null;
	if(args.containsKey("id"))
	    sc = all.get(Integer.parseInt(args.get("id")));
	else if(args.containsKey("name"))
	    sc = all.byname(args.get("name"));
	if(sc == null)
	    throw(new IllegalArgumentException("No such scenario"));
	if(sc.steps.isEmpty())
	    throw(new IllegalStateException("Scenario \"" + sc.name + "\" has no steps"));
	BotManager mgr = ctx.mgr();
	/* Variables: every other argument fills $NAME in the steps, e.g.
	 * "scenario name=Pumpkins AREA=\"Pumpkin field\" MODE=quality" with a
	 * step "farm area=$AREA mode=$MODE" (one scenario, many fields). */
	Map<String, String> vars = new HashMap<>(args);
	vars.remove("id");
	vars.remove("name");
	Set<String> missing = new TreeSet<>();
	for(String s : sc.steps)
	    missing.addAll(variables(s));
	missing.removeAll(vars.keySet());
	if(!missing.isEmpty())
	    throw(new IllegalArgumentException("Scenario \"" + sc.name + "\" needs a value for " + String.join(", ", missing) +
					       " (e.g. scenario name=... " + missing.iterator().next() + "=...)"));
	ctx.log("Scenario \"%s\": %d step%s", sc.name, sc.steps.size(), (sc.steps.size() == 1) ? "" : "s");
	int failed = 0;
	for(int i = 0; i < sc.steps.size(); i++) {
	    ctx.check();
	    /* A default job asked to get clear for another job: the scenario ends between two steps. */
	    if(mgr.yieldasked || mgr.yielded) {
		ctx.log("Scenario \"%s\": stepping aside for another job before step %d", sc.name, i + 1);
		mgr.yielded = true;
		return;
	    }
	    String line = fill(sc.steps.get(i), vars);
	    List<BotManager.Step> steps = mgr.parsejob(line);
	    for(BotManager.Step st : steps) {
		if(st.bot.equals("scenario"))
		    throw(new IllegalStateException("A scenario can't run another scenario"));
		ctx.log("Scenario \"%s\" step %d/%d: %s", sc.name, i + 1, sc.steps.size(), line);
		try {
		    mgr.runstep(st);
		} catch(BotContext.Stopped e) {
		    throw(e);
		} catch(Exception e) {
		    failed++;
		    ctx.log("Scenario \"%s\" step %d failed: %s", sc.name, i + 1, e.getMessage());
		    if(sc.stoponfail)
			throw(new IllegalStateException("stopped at step " + (i + 1) + " (" + line + ")"));
		}
		/* Went to bed: logged out, so the scenario ends here. */
		if(mgr.gone) {
		    ctx.log("Scenario \"%s\": went to bed at step %d", sc.name, i + 1);
		    return;
		}
	    }
	}
	if(failed > 0)
	    throw(new IllegalStateException(failed + " step" + ((failed == 1) ? "" : "s") + " failed"));
	ctx.log("Scenario \"%s\" done", sc.name);
    }

    private static final java.util.regex.Pattern VAR = java.util.regex.Pattern.compile("\\$\\{?([A-Za-z][A-Za-z0-9_]*)\\}?");

    /* The $NAME variables used in a step. */
    public static Set<String> variables(String step) {
	Set<String> ret = new TreeSet<>();
	java.util.regex.Matcher m = VAR.matcher(step);
	while(m.find())
	    ret.add(m.group(1));
	return(ret);
    }

    /* step with $NAME (or ${NAME}) replaced by its value, quoted if needed. */
    public static String fill(String step, Map<String, String> vars) {
	java.util.regex.Matcher m = VAR.matcher(step);
	StringBuffer out = new StringBuffer();
	while(m.find()) {
	    String v = vars.get(m.group(1));
	    m.appendReplacement(out, java.util.regex.Matcher.quoteReplacement((v == null) ? m.group() : BotManager.quote(v)));
	}
	m.appendTail(out);
	return(out.toString());
    }
}
