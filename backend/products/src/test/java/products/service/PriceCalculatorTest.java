package products.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

import products.service.PriceCalculator.ProxyBid;
import products.service.PriceCalculator.Standing;

class PriceCalculatorTest {
    private static final int ANN = 1, BOB = 2;
    private static final BigDecimal STEP = money(10);

    private static BigDecimal money(long amount) {
        return BigDecimal.valueOf(amount);
    }

    private static void assertStanding(Integer leader, long price, Standing actual) {
        assertEquals(leader, actual.leaderId());
        assertEquals(0, money(price).compareTo(actual.price()), "price " + actual.price());
    }

    @Test
    void firstBidLeadsAtTheStartingPrice() {
        Standing start = new Standing(null, money(100));
        assertEquals(money(100), PriceCalculator.minimumBid(start, STEP));
        assertStanding(ANN, 100, PriceCalculator.afterBid(start, STEP, ANN, money(500), List.of()));
    }

    @Test
    void higherMaximumWinsOneStepAboveTheSecond() {
        Standing annLeads = new Standing(ANN, money(100));
        List<ProxyBid> ann = List.of(new ProxyBid(ANN, money(500)));
        assertStanding(ANN, 210, PriceCalculator.afterBid(annLeads, STEP, BOB, money(200), ann));
        assertStanding(BOB, 510, PriceCalculator.afterBid(annLeads, STEP, BOB, money(900), ann));
        // Never above the leader's own maximum
        assertStanding(BOB, 505, PriceCalculator.afterBid(annLeads, STEP, BOB, money(505), ann));
    }

    @Test
    void earlierBidWinsATie() {
        Standing annLeads = new Standing(ANN, money(100));
        assertStanding(ANN, 500, PriceCalculator.afterBid(annLeads, STEP, BOB, money(500),
            List.of(new ProxyBid(ANN, money(500)))));
    }

    @Test
    void leaderRaisingTheirMaximumDoesNotPayMore() {
        Standing annLeads = new Standing(ANN, money(210));
        assertStanding(ANN, 210, PriceCalculator.afterBid(annLeads, STEP, ANN, money(900),
            List.of(new ProxyBid(BOB, money(200)))));
    }

    @Test
    void removingABidderNeverRaisesThePrice() {
        Standing annLeads = new Standing(ANN, money(210));
        assertStanding(null, 100, PriceCalculator.afterRemoval(annLeads, money(100), STEP, List.of()));
        assertStanding(ANN, 100, PriceCalculator.afterRemoval(annLeads, money(100), STEP,
            List.of(new ProxyBid(ANN, money(500)))));
        assertStanding(ANN, 210, PriceCalculator.afterRemoval(annLeads, money(100), STEP,
            List.of(new ProxyBid(ANN, money(500)), new ProxyBid(BOB, money(400)))));
    }

    /** Random auctions, checked against the rules rather than against expected numbers. */
    @Test
    void rulesHoldForRandomAuctions() {
        for (long seed = 0; seed < 3_000; seed++) {
            Random random = new Random(seed);
            BigDecimal starting = money(random.nextInt(1_000) + 1);
            BigDecimal step = money(random.nextInt(50) + 1);
            Standing standing = new Standing(null, starting);
            List<ProxyBid> ranking = new ArrayList<>(); // kept in the order the bids arrived

            for (int turn = 0; turn < 25; turn++) {
                String at = "seed " + seed + ", turn " + turn;
                Standing before = standing;
                int bidder = random.nextInt(5) + 1;

                if (random.nextInt(10) == 0) {
                    ranking.removeIf(bid -> bid.bidderId() == bidder);
                    standing = PriceCalculator.afterRemoval(before, starting, step, sorted(ranking));
                    assertTrue(standing.price().compareTo(before.price()) <= 0, at);
                } else {
                    boolean leading = Integer.valueOf(bidder).equals(before.leaderId());
                    BigDecimal least = leading ? maximumOf(ranking, bidder).add(BigDecimal.ONE)
                        : PriceCalculator.minimumBid(before, step);
                    BigDecimal maximum = least.add(money(random.nextInt(200)));
                    ranking.removeIf(bid -> bid.bidderId() == bidder);
                    standing = PriceCalculator.afterBid(before, step, bidder, maximum, sorted(ranking));
                    ranking.add(new ProxyBid(bidder, maximum));
                    assertTrue(standing.price().compareTo(before.price()) >= 0, at);
                    if (leading) {
                        assertEquals(before, standing, at);
                    }
                }

                if (ranking.isEmpty()) {
                    assertEquals(new Standing(null, starting), standing, at);
                } else {
                    ProxyBid best = sorted(ranking).get(0);
                    assertEquals(best.bidderId(), standing.leaderId(), at);
                    assertTrue(standing.price().compareTo(best.maxAmount()) <= 0, at);
                    assertTrue(standing.price().compareTo(starting) >= 0, at);
                }
            }
        }
    }

    private static List<ProxyBid> sorted(List<ProxyBid> byArrival) {
        // The sort is stable, so an earlier bid stays ahead on a tie
        return byArrival.stream().sorted(Comparator.comparing(ProxyBid::maxAmount).reversed()).toList();
    }

    private static BigDecimal maximumOf(List<ProxyBid> ranking, int bidder) {
        return ranking.stream().filter(bid -> bid.bidderId() == bidder).findFirst().orElseThrow().maxAmount();
    }
}
