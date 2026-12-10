package haven.bot.scripts;

import haven.bot.*;
import java.util.*;

/*
 * blocks count=N wood=any|NAME logs=AREA
 * Chops N wooden blocks from the logs in a Logs area with the axe and stores them where blocks go (LogWork).
 */
public class BlockBot extends Bot {
    public void run(BotContext ctx, Map<String, String> args) throws Exception {
	LogWork.run(ctx, args, LogWork.BLOCKS);
    }
}
