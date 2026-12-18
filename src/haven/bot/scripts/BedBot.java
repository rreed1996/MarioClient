package haven.bot.scripts;

import haven.bot.*;
import java.util.*;

/*
 * bed: walks to a bed in a Bed area (the character's own, else a shared one) and sleeps, which logs the
 * character out. Always the last step of a job. See haven.bot.Bed.
 */
public class BedBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) {
	Bed.sleep(ctx);
    }
}
