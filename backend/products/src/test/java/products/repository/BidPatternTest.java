package products.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.auction.utils.TimeUtils;

import products.AuctionIntegrationTest;
import products.repository.BidPatternRepository.SuspiciousPair;

class BidPatternTest extends AuctionIntegrationTest {
    private static final int SHILL = 2, FAN = 3, COLLECTOR = 4, OTHER_SELLER = 5;

    @Autowired BidPatternRepository patterns;

    private void ended(int id, int seller, int winner, int... bidders) {
        product(id, -3600);
        db.update("UPDATE products SET status = 'ended', seller_id = ?, highest_bidder_id = ? WHERE id = ?",
            seller, winner, id);
        for (int bidder : bidders) {
            db.update("INSERT INTO bids (product_id, bidder_id, amount) VALUES (?, ?, 1), (?, ?, 2)",
                id, bidder, id, bidder);
        }
    }

    private List<SuspiciousPair> find(int minAuctions) {
        return patterns.findSuspiciousPairs(TimeUtils.now().minusDays(90), minAuctions).collectList().block();
    }

    @Test
    void findsTheBidderWhoOnlyPushesOneSellersPrices() {
        for (int id = 1; id <= 6; id++) {
            ended(id, SELLER, FAN, SHILL, FAN, COLLECTOR);
        }
        // The collector never wins either, but bids everywhere
        for (int id = 7; id <= 13; id++) {
            ended(id, OTHER_SELLER + id, FIRST_BIDDER + BIDDERS - 1, COLLECTOR);
        }

        assertEquals(List.of(new SuspiciousPair(SELLER, "User 1", SHILL, "User 2", 6, 0, 6)), find(5));
        assertEquals(List.of(), find(7));

        db.update("UPDATE products SET ends_at = ends_at - INTERVAL 100 DAY WHERE id = 1");
        assertEquals(5, find(5).get(0).sharedAuctions());
    }
}
