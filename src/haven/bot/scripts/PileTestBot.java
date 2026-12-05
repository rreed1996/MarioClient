package haven.bot.scripts;

import haven.*;
import haven.bot.*;
import java.util.function.*;

/**
 * piletest item= count= area= approach=new|old|both rounds=1 (Stockpile
 * testing): takes the item out of the area's stockpiles (FetchBot.frompiles:
 * Shift+right-click for whole piles, the window for part of one) and puts
 * it all back (Stockpiles.store: Shift+Ctrl fill, new piles packed), timed.
 * With the new approach, piles buried in a block are passed over and taking
 * works from the outside in. See StorageTest.
 */
public class PileTestBot extends StorageTest {
    String role() {return("piletest");}
    String title() {return("Stockpile testing");}
    String noun() {return("pile");}
    Predicate<Gob> objects() {return(BotContext.named(Stockpiles.PILES));}

    void take(BotContext ctx, haven.Area tiles, Predicate<String> wantname, Predicate<WItem> want, IntSupplier need) {
	FetchBot.frompiles(ctx, tiles, wantname, need);
    }

    int put(BotContext ctx, haven.Area tiles, Predicate<WItem> want) {
	return(new Stockpiles(ctx, tiles, false).store(want));
    }
}
