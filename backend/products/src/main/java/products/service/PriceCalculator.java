package products.service;

import java.math.BigDecimal;
import java.util.List;

/**
 * Proxy bidding rules. Pure functions: placing a bid and banning a bidder share
 * them, and they can be tested without a database.
 *
 * <p>Rivals are always given best first: highest maximum, then earliest bid.
 */
final class PriceCalculator {

    /** One bidder's secret maximum. */
    record ProxyBid(int bidderId, BigDecimal maxAmount) {}

    /** The public price and who leads at it; nobody leads when {@code leaderId} is null. */
    record Standing(Integer leaderId, BigDecimal price) {}

    private PriceCalculator() {
    }

    /** What a bidder who is not leading must offer at least. */
    static BigDecimal minimumBid(Standing current, BigDecimal step) {
        return current.leaderId() == null ? current.price() : current.price().add(step);
    }

    /**
     * Standing after a bidder sets a new maximum. The new bid is the latest one,
     * so an equal maximum placed earlier beats it.
     *
     * @param rivals everyone else's maximums, best first
     */
    static Standing afterBid(Standing current, BigDecimal step, int bidderId, BigDecimal newMax, List<ProxyBid> rivals) {
        // Raising your own maximum while leading must not raise the price against yourself
        if (rivals.isEmpty() || Integer.valueOf(bidderId).equals(current.leaderId())) {
            return new Standing(bidderId, current.price());
        }
        ProxyBid rival = rivals.get(0);
        return newMax.compareTo(rival.maxAmount()) > 0
            ? new Standing(bidderId, contested(current.price(), step, newMax, rival.maxAmount()))
            : new Standing(rival.bidderId(), contested(current.price(), step, rival.maxAmount(), newMax));
    }

    /** Standing after a bidder was removed. The price may fall, but never rises. */
    static Standing afterRemoval(Standing current, BigDecimal startingPrice, BigDecimal step, List<ProxyBid> remaining) {
        if (remaining.isEmpty()) {
            return new Standing(null, startingPrice);
        }
        ProxyBid leader = remaining.get(0);
        BigDecimal price = remaining.size() == 1
            ? startingPrice
            : remaining.get(1).maxAmount().add(step).min(leader.maxAmount());
        return new Standing(leader.bidderId(), price.min(current.price()));
    }

    private static BigDecimal contested(BigDecimal currentPrice, BigDecimal step, BigDecimal first, BigDecimal second) {
        // Bids are above the current price, so the max only matters for prices set before these rules
        return second.add(step).max(currentPrice).min(first);
    }
}
