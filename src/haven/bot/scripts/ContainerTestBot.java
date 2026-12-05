package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.function.*;

/**
 * conttest item= count= area= approach=new|old|both rounds=1 (Container
 * testing): takes the item out of the area's cabinets, chests and the like
 * (FetchBot.fromcontainers) and puts it all back (StoreBot.deposit), timed.
 * See StorageTest.
 */
public class ContainerTestBot extends StorageTest {
    String role() {return("conttest");}
    String title() {return("Container testing");}
    String noun() {return("container");}
    Predicate<Gob> objects() {return(BotContext.named(StoreBot.DEFCONTAINERS));}

    void take(BotContext ctx, haven.Area tiles, Predicate<String> wantname, Predicate<WItem> want, IntSupplier need) {
	FetchBot.fromcontainers(ctx, tiles, want, need, false);
    }

    int put(BotContext ctx, haven.Area tiles, Predicate<WItem> want) {
	return(StoreBot.deposit(ctx, tiles, want, StoreBot.DEFCONTAINERS, null));
    }
}
