package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.function.*;

/*
 * conttest item= count= area= approach=new|old|both rounds=1
 * See StorageTest.
 */
public class ContainerTestBot extends StorageTest {
    String role() {return("conttest");}
    String title() {return("Container testing");}
    String noun() {return("container");}
    Predicate<Gob> objects() {return(BotContext.named(Storing.DEFCONTAINERS));}

    void take(BotContext ctx, haven.Area tiles, Predicate<String> wantname, Predicate<WItem> want, IntSupplier need) {
	Taking.fromcontainers(ctx, tiles, want, need, false);
    }

    int put(BotContext ctx, haven.Area tiles, Predicate<WItem> want) {
	return(Storing.deposit(ctx, tiles, want, Storing.DEFCONTAINERS, null));
    }
}
