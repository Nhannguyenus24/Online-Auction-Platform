package products.repository;

import java.time.LocalDateTime;

import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import com.auction.entities.database.Product;

import reactor.core.publisher.Flux;

/** Looks for patterns over many auctions. Reads a lot, so only for admins. */
public interface BidPatternRepository extends Repository<Product, Integer> {

    /** @param allAuctions how many auctions of any seller the bidder took part in */
    record SuspiciousPair(int sellerId, String sellerName, int bidderId, String bidderName,
                          int sharedAuctions, int wonAuctions, int allAuctions) {}

    /**
     * A second account that only pushes up the price takes part in many auctions
     * of one seller, wins almost none (10% or less), and bids on little else
     * (at least half of its auctions are this seller's).
     */
    @Query("""
        WITH took_part AS (
            SELECT DISTINCT p.seller_id, b.bidder_id, p.id AS product_id,
                   COALESCE(p.highest_bidder_id = b.bidder_id, FALSE) AS won
            FROM products p JOIN bids b ON b.product_id = p.id
            WHERE p.status = 'ended' AND p.ends_at >= :since
        ), pairs AS (
            SELECT seller_id, bidder_id, COUNT(*) AS shared, SUM(won) AS won,
                   SUM(COUNT(*)) OVER (PARTITION BY bidder_id) AS total
            FROM took_part GROUP BY seller_id, bidder_id
        )
        SELECT pairs.seller_id AS seller_id, s.full_name AS seller_name,
               pairs.bidder_id AS bidder_id, b.full_name AS bidder_name,
               CAST(shared AS SIGNED) AS shared_auctions, CAST(won AS SIGNED) AS won_auctions,
               CAST(total AS SIGNED) AS all_auctions
        FROM pairs JOIN users s ON s.id = pairs.seller_id JOIN users b ON b.id = pairs.bidder_id
        WHERE shared >= :minAuctions AND won * 10 <= shared AND shared * 2 >= total
        ORDER BY shared - won DESC, seller_id, bidder_id
        LIMIT 100
        """)
    Flux<SuspiciousPair> findSuspiciousPairs(@Param("since") LocalDateTime since, @Param("minAuctions") int minAuctions);
}
