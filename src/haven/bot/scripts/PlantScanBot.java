package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.*;

/**
 * plants
 *
 * Looks at every plant object loaded around the player (owner: all the
 * crops to be farmed are on one screen) and says, per kind, what the
 * client knows about it and what is missing. Moves nothing.
 *  - farming engine (Crops): its group and harvest stage, or "not in it";
 *  - crop stage markers (CropMarker.STAGES): final and seed stage, or
 *    "unknown" (shown with a grey circle);
 *  - the stages seen now, and a warning when one is above the known final
 *    stage (the table is wrong).
 * The report goes to the bot log and to ~/.haven-bot/plantscan.txt.
 */
public class PlantScanBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) {
	Map<String, TreeMap<Integer, Integer>> kinds = new TreeMap<>();
	for(Gob g : ctx.gobs(BotContext.named(GameFacts.s("dir.plants")))) {
	    String r = BotContext.resname(g);
	    if((r == null) || !r.startsWith(GameFacts.s("dir.plants")))
		continue;
	    kinds.computeIfAbsent(r.substring(GameFacts.s("dir.plants").length()), k -> new TreeMap<>())
		.merge(CropMarker.stage(g), 1, Integer::sum);
	}
	if(kinds.isEmpty()) {
	    ctx.log("Plant scan: no plants loaded around you");
	    return;
	}
	List<String> out = new ArrayList<>(), noengine = new ArrayList<>(), nostages = new ArrayList<>(), wrong = new ArrayList<>();
	int total = 0;
	for(Map.Entry<String, TreeMap<Integer, Integer>> e : kinds.entrySet()) {
	    String k = e.getKey();
	    int n = 0;
	    for(int c : e.getValue().values())
		n += c;
	    total += n;
	    Crops.Crop crop = Crops.find(k);
	    int[] st = CropMarker.STAGES.get(k);
	    int maxseen = e.getValue().lastKey();
	    StringBuilder sb = new StringBuilder();
	    sb.append(k).append(": ").append(n).append(" plant(s), stages seen ");
	    List<String> ss = new ArrayList<>();
	    for(Map.Entry<Integer, Integer> s : e.getValue().entrySet())
		ss.add(s.getKey() + "x" + s.getValue());
	    sb.append(String.join(" ", ss));
	    if(crop != null)
		sb.append("; farming engine: ").append(crop.title).append(" (").append(crop.group).append(", harvest at ").append(crop.stage)
		    .append((crop.seedstage >= 0) ? (", seeds at " + crop.seedstage) : "").append(")");
	    else {
		sb.append("; farming engine: NOT IN IT");
		noengine.add(k);
	    }
	    if(st != null)
		sb.append("; markers: final ").append(st[0]).append((st[1] >= 0) ? (", seeds " + st[1]) : "");
	    else {
		sb.append("; markers: UNKNOWN stages");
		nostages.add(k);
	    }
	    int fin = (crop != null) ? crop.stage : ((st != null) ? st[0] : -1);
	    if((fin >= 0) && (maxseen > fin)) {
		sb.append("; WARNING: stage ").append(maxseen).append(" seen, above the known final ").append(fin);
		wrong.add(k + " (seen " + maxseen + ", known final " + fin + ")");
	    }
	    out.add(sb.toString());
	}
	out.add(0, String.format("Plant scan: %d plant(s) of %d kind(s)", total, kinds.size()));
	out.add(noengine.isEmpty() ? "Every kind here is in the farming engine." : "Not in the farming engine yet (need their group and stages): " + String.join(", ", noengine));
	out.add(nostages.isEmpty() ? "Every kind here has known stages for the markers." : "Stages unknown (grey markers; need the final and any seed stage): " + String.join(", ", nostages));
	if(!wrong.isEmpty())
	    out.add("Stage data looks wrong for: " + String.join(", ", wrong));
	for(String l : out)
	    ctx.log("%s", l);
	Store.write("plantscan.txt", out);
	ctx.log("Plant scan saved to ~/.haven-bot/plantscan.txt");
    }
}
