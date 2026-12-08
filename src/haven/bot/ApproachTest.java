package haven.bot;

import haven.*;

/*
 * Test for the herd approach (pref mc-approachtest): while on, Shift+right-click on an animal
 * starts the job "approach id=GOB", which reaches it the way the herd bots do and Inspects it.
 */
public class ApproachTest {
    public static boolean on = Utils.getprefb("mc-approachtest", false);

    public static void seton(boolean v) {
	on = v;
	Utils.setprefb("mc-approachtest", v);
    }

    /* Called from MapView's click: true when the click was taken for the test (not sent to the game). */
    public static boolean click(MapView map, ClickData inf, int button) {
	/* A bot waiting for the player to point at an object takes the click first. */
	if(ClickPick.click(map, inf, button))
	    return(true);
	if(!on || (button != 3) || !map.ui.modshift || (inf == null))
	    return(false);
	Gob g = null;
	if(inf.ci instanceof Gob.GobClick)
	    g = ((Gob.GobClick)inf.ci).gob;
	else if(inf.ci instanceof Composited.CompositeClick)
	    g = ((Composited.CompositeClick)inf.ci).gi.gob;
	if((g == null) || !HerdLabel.animal(GobView.resname(g)))
	    return(false);
	GameUI gui = map.getparent(GameUI.class);
	if(gui == null)
	    return(false);
	BotManager.get(gui).startjob("approach id=" + g.id);
	return(true);
    }
}
