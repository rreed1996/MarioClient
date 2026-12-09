package haven.bot.scripts;

import haven.bot.*;
import java.util.*;

/*
 * boards count=N wood=any|NAME logs=AREA
 * Saws N boards from the logs in a Logs area and stores them where boards go (LogWork).
 */
public class SawBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	LogWork.run(ctx, args, LogWork.BOARDS);
    }
}
