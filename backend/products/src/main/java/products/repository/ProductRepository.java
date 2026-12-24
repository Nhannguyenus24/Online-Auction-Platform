package products.repository;

import java.time.LocalDateTime;

import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.auction.entities.database.Product;
import com.auction.entities.database.User;
import com.auction.entities.record.BannedProductRecord;
import com.auction.entities.record.BidHistoryRowRecord;
import com.auction.entities.record.BidRowRecord;
import com.auction.entities.record.ImageRowRecord;
import com.auction.entities.record.ProductDetailsRecord;
import com.auction.entities.record.ProductRowRecord;
import com.auction.entities.record.QuestionRowRecord;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Repository
public interface ProductRepository extends R2dbcRepository<Product, Integer>{
    
    // Find product by id
    Mono<Product> findById(Integer id);
    
    // Find product by id with pessimistic lock (SELECT ... FOR UPDATE)
    @Query("SELECT * FROM products WHERE id = :productId FOR UPDATE")
    Mono<Product> findByIdForUpdate(@Param("productId") Integer productId);
    
    // Update product status by id
    @Query("UPDATE products SET status = :status, updated_at = CURRENT_TIMESTAMP WHERE id = :productId")
    Mono<Void> updateStatus(@Param("productId") Integer productId, @Param("status") String status);

    // Active auctions whose end time has passed, oldest first
    @Query("SELECT id FROM products WHERE status = 'active' AND ends_at <= :now ORDER BY ends_at LIMIT :limit")
    Flux<Integer> findDueAuctionIds(@Param("now") LocalDateTime now, @Param("limit") int limit);

    /**
     * End an auction if it is still active and due.
     * @return 1 for the single caller that ended it, 0 if it was extended or already ended
     */
    @Modifying
    @Query("UPDATE products SET status = 'ended', updated_at = CURRENT_TIMESTAMP "
        + "WHERE id = :productId AND status = 'active' AND ends_at <= :now")
    Mono<Integer> claimDueAuction(@Param("productId") Integer productId, @Param("now") LocalDateTime now);

    /**
     * Winner of an auction. A bidder's maximum is their latest bid; the highest
     * maximum wins, the earliest one on a tie. Banned bidders are skipped.
     */
    @Query("""
        SELECT b.bidder_id
        FROM bids b
        JOIN (SELECT MAX(id) AS id FROM bids WHERE product_id = :productId GROUP BY bidder_id) latest
          ON latest.id = b.id
        WHERE NOT EXISTS (SELECT 1 FROM product_bans pb
                          WHERE pb.product_id = b.product_id AND pb.user_id = b.bidder_id)
        ORDER BY b.amount DESC, b.id ASC
        LIMIT 1
        """)
    Mono<Integer> findWinnerId(@Param("productId") Integer productId);

    // Increment product view count
    @Query("UPDATE products SET views_count = views_count + 1 WHERE id = :productId")
    Mono<Void> incrementViewCount(@Param("productId") Integer productId);

    // ==================== Guest Service Methods ====================
    
    // Get top products ending soon (ordered by end time ascending)
    @Query("""
        SELECT p.id, p.seller_id, p.category_id, c.name as category_name,
               p.title, p.description, p.starting_price, p.current_price,
               p.step_price, p.buy_now_price, p.starts_at, p.ends_at,
               p.is_auto_extend, p.auto_extend_seconds, p.status, p.views_count,
               p.bids_count, p.created_at, p.updated_at, u.full_name as seller_name,
               u.positive_reviews as seller_positive_reviews,
               u.negative_reviews as seller_negative_reviews
        FROM products p
        LEFT JOIN categories c ON p.category_id = c.id
        LEFT JOIN users u ON p.seller_id = u.id
        WHERE p.status = 'active' AND p.ends_at > CURRENT_TIMESTAMP
        ORDER BY p.ends_at ASC
        LIMIT :limit
        """)
    Flux<ProductRowRecord> getTopEndingProducts(@Param("limit") int limit);
    
    // Get top products with most bids
    @Query("""
        SELECT p.id, p.seller_id, p.category_id, c.name as category_name,
               p.title, p.description, p.starting_price, p.current_price,
               p.step_price, p.buy_now_price, p.starts_at, p.ends_at,
               p.is_auto_extend, p.auto_extend_seconds, p.status, p.views_count,
               p.bids_count, p.created_at, p.updated_at, u.full_name as seller_name,
               u.positive_reviews as seller_positive_reviews,
               u.negative_reviews as seller_negative_reviews
        FROM products p
        LEFT JOIN categories c ON p.category_id = c.id
        LEFT JOIN users u ON p.seller_id = u.id
        WHERE p.status = 'active'
        ORDER BY p.bids_count DESC
        LIMIT :limit
        """)
    Flux<ProductRowRecord> getTopBidCountProducts(@Param("limit") int limit);
    
    // Get top products with the highest price
    @Query("""
        SELECT p.id, p.seller_id, p.category_id, c.name as category_name,
               p.title, p.description, p.starting_price, p.current_price,
               p.step_price, p.buy_now_price, p.starts_at, p.ends_at,
               p.is_auto_extend, p.auto_extend_seconds, p.status, p.views_count,
               p.bids_count, p.created_at, p.updated_at, u.full_name as seller_name,
               u.positive_reviews as seller_positive_reviews,
               u.negative_reviews as seller_negative_reviews
        FROM products p
        LEFT JOIN categories c ON p.category_id = c.id
        LEFT JOIN users u ON p.seller_id = u.id
        WHERE p.status = 'active'
        ORDER BY p.current_price DESC
        LIMIT :limit
        """)
    Flux<ProductRowRecord> getTopPriceProducts(@Param("limit") int limit);
    
    // Count products by category with filters
    @Query("""
        SELECT COUNT(*) FROM products p
        WHERE p.category_id = :categoryId
              AND p.status = COALESCE(:status, 'active')
              AND p.current_price >= COALESCE(:minPrice, 0)
              AND p.current_price <= COALESCE(:maxPrice, 9999999)
              AND (COALESCE(:searchKeyword, '') = '' OR MATCH(p.title) AGAINST(:searchKeyword IN BOOLEAN MODE))
        """)
    Mono<Integer> countProductsByCategory(
        @Param("categoryId") Integer categoryId,
        @Param("status") String status,
        @Param("minPrice") Double minPrice,
        @Param("maxPrice") Double maxPrice,
        @Param("searchKeyword") String searchKeyword);
    
    // Get product images by product id
    @Query("SELECT id, product_id, url, is_primary, created_at FROM product_images WHERE product_id = :productId ORDER BY is_primary DESC")
    Flux<ImageRowRecord> getProductImages(@Param("productId") Integer productId);
    
    // List products by name with full text search, filters, sorting, and pagination
    @Query("""
        SELECT p.id, p.seller_id, p.category_id, c.name as category_name,
               p.title, p.description, p.starting_price, p.current_price,
               p.step_price, p.buy_now_price, p.starts_at, p.ends_at,
               p.is_auto_extend, p.auto_extend_seconds, p.status, p.views_count,
               p.bids_count, p.created_at, p.updated_at, u.full_name as seller_name,
               u.positive_reviews as seller_positive_reviews,
               u.negative_reviews as seller_negative_reviews,
               CASE 
                   WHEN MAX_BID.bidder_id IS NOT NULL THEN
                       CONCAT(SUBSTRING(u2.email, 1, 3), '***@', SUBSTRING(u2.email, LOCATE('@', u2.email) + 1))
                   ELSE NULL
               END as highest_bidder_masked
        FROM products p
        LEFT JOIN categories c ON p.category_id = c.id
        LEFT JOIN users u ON p.seller_id = u.id
        LEFT JOIN (
            SELECT b1.product_id, b1.bidder_id
            FROM bids b1
            WHERE b1.id = (
                SELECT MIN(b2.id)
                FROM bids b2
                WHERE b2.product_id = b1.product_id 
                AND b2.amount = (SELECT MAX(amount) FROM bids WHERE product_id = b1.product_id)
            )
        ) MAX_BID ON p.id = MAX_BID.product_id
        LEFT JOIN users u2 ON MAX_BID.bidder_id = u2.id
        WHERE (COALESCE(:status, '') = '' OR p.status = :status)
              AND p.current_price >= COALESCE(:minPrice, 0)
              AND p.current_price <= COALESCE(:maxPrice, 999999999)
              AND (COALESCE(:searchKeyword, '') = '' OR MATCH(p.title) AGAINST(:searchKeyword IN BOOLEAN MODE))
        GROUP BY p.id, p.seller_id, p.category_id, c.name, p.title, p.description, 
                 p.starting_price, p.current_price, p.step_price, p.buy_now_price, 
                 p.starts_at, p.ends_at, p.is_auto_extend, p.auto_extend_seconds, 
                 p.status, p.views_count, p.bids_count, p.created_at, p.updated_at, 
                 u.full_name, u.positive_reviews, u.negative_reviews, MAX_BID.bidder_id, u2.email
        ORDER BY
            CASE WHEN :sortOrder = 'ENDING_SOON_DESC' THEN p.ends_at END ASC,
            CASE WHEN :sortOrder = 'ENDING_SOON_ASC' THEN p.ends_at END DESC,
            CASE WHEN :sortOrder = 'PRICE_ASC' THEN p.current_price END ASC,
            CASE WHEN :sortOrder = 'PRICE_DESC' THEN p.current_price END DESC,
            CASE WHEN :sortOrder = 'NEWEST_FIRST' THEN p.created_at END DESC,
            CASE WHEN :sortOrder = 'OLDEST_FIRST' THEN p.created_at END ASC,
            CASE WHEN :sortOrder = 'MOST_BIDS' THEN p.bids_count END DESC,
            CASE WHEN :sortOrder = 'MOST_VIEWS' THEN p.views_count END DESC
        LIMIT :limit OFFSET :offset
        """)
    Flux<ProductRowRecord> listProductsByNameAdvanced(
        @Param("searchKeyword") String searchKeyword,
        @Param("minPrice") Double minPrice,
        @Param("maxPrice") Double maxPrice,
        @Param("status") String status,
        @Param("sortOrder") String sortOrder,
        @Param("limit") int limit,
        @Param("offset") int offset);
    
    // Count products by name with filters
    @Query("""
        SELECT COUNT(*) FROM products p
        WHERE (COALESCE(:status, '') = '' OR p.status = :status)
              AND p.current_price >= COALESCE(:minPrice, 0)
              AND p.current_price <= COALESCE(:maxPrice, 999999999)
              AND (COALESCE(:searchKeyword, '') = '' OR MATCH(p.title) AGAINST(:searchKeyword IN BOOLEAN MODE))
        """)
    Mono<Integer> countProductsByName(
        @Param("searchKeyword") String searchKeyword,
        @Param("minPrice") Double minPrice,
        @Param("maxPrice") Double maxPrice,
        @Param("status") String status);

    // ==================== List Products by Category (with filters and sorting) ====================
    
    // List products by category with full text search, filters, sorting, and pagination
    @Query("""
        SELECT p.id, p.seller_id, p.category_id, c.name as category_name,
               p.title, p.description, p.starting_price, p.current_price,
               p.step_price, p.buy_now_price, p.starts_at, p.ends_at,
               p.is_auto_extend, p.auto_extend_seconds, p.status, p.views_count,
               p.bids_count, p.created_at, p.updated_at, u.full_name as seller_name,
               u.positive_reviews as seller_positive_reviews,
               u.negative_reviews as seller_negative_reviews,
               CASE 
                   WHEN MAX_BID.bidder_id IS NOT NULL THEN
                       CONCAT(SUBSTRING(u2.email, 1, 3), '***@', SUBSTRING(u2.email, LOCATE('@', u2.email) + 1))
                   ELSE NULL
               END as highest_bidder_masked
        FROM products p
        LEFT JOIN categories c ON p.category_id = c.id
        LEFT JOIN users u ON p.seller_id = u.id
        LEFT JOIN (
            SELECT b1.product_id, b1.bidder_id
            FROM bids b1
            WHERE b1.id = (
                SELECT MIN(b2.id)
                FROM bids b2
                WHERE b2.product_id = b1.product_id 
                AND b2.amount = (SELECT MAX(amount) FROM bids WHERE product_id = b1.product_id)
            )
        ) MAX_BID ON p.id = MAX_BID.product_id
        LEFT JOIN users u2 ON MAX_BID.bidder_id = u2.id
        WHERE p.category_id = :categoryId
              AND (COALESCE(:status, '') = '' OR p.status = :status)
              AND p.current_price >= COALESCE(:minPrice, 0)
              AND p.current_price <= COALESCE(:maxPrice, 999999999)
              AND (COALESCE(:searchKeyword, '') = '' OR MATCH(p.title) AGAINST(:searchKeyword IN BOOLEAN MODE))
        GROUP BY p.id, p.seller_id, p.category_id, c.name, p.title, p.description, 
                 p.starting_price, p.current_price, p.step_price, p.buy_now_price, 
                 p.starts_at, p.ends_at, p.is_auto_extend, p.auto_extend_seconds, 
                 p.status, p.views_count, p.bids_count, p.created_at, p.updated_at, 
                 u.full_name, u.positive_reviews, u.negative_reviews, MAX_BID.bidder_id, u2.email
        ORDER BY
            CASE WHEN :sortOrder = 'ENDING_SOON_DESC' THEN p.ends_at END ASC,
            CASE WHEN :sortOrder = 'ENDING_SOON_ASC' THEN p.ends_at END DESC,
            CASE WHEN :sortOrder = 'PRICE_ASC' THEN p.current_price END ASC,
            CASE WHEN :sortOrder = 'PRICE_DESC' THEN p.current_price END DESC,
            CASE WHEN :sortOrder = 'NEWEST_FIRST' THEN p.created_at END DESC,
            CASE WHEN :sortOrder = 'OLDEST_FIRST' THEN p.created_at END ASC,
            CASE WHEN :sortOrder = 'MOST_BIDS' THEN p.bids_count END DESC,
            CASE WHEN :sortOrder = 'MOST_VIEWS' THEN p.views_count END DESC
        LIMIT :limit OFFSET :offset
        """)
    Flux<ProductRowRecord> listProductsByCategoryAdvanced(
        @Param("categoryId") Integer categoryId,
        @Param("searchKeyword") String searchKeyword,
        @Param("minPrice") Double minPrice,
        @Param("maxPrice") Double maxPrice,
        @Param("status") String status,
        @Param("sortOrder") String sortOrder,
        @Param("limit") int limit,
        @Param("offset") int offset);
    
    // ==================== Bidder Service Methods ====================
    
    // Get product details with seller info, images, and user-specific data
    @Query("""
        SELECT p.id, p.seller_id, p.category_id, c.name as category_name,
               p.title, p.description, p.starting_price, p.current_price,
               p.step_price, p.buy_now_price, p.starts_at, p.ends_at,
               p.is_auto_extend, p.auto_extend_seconds, p.status, p.views_count,
               p.bids_count, p.created_at, p.updated_at,
               u.id as seller_id, u.full_name as seller_name, u.email as seller_email,
               u.positive_reviews as seller_positive_reviews,
               u.negative_reviews as seller_negative_reviews
        FROM products p
        LEFT JOIN categories c ON p.category_id = c.id
        LEFT JOIN users u ON p.seller_id = u.id
        WHERE p.id = :productId
        """)
    Mono<ProductDetailsRecord> getProductDetailsForBidder(@Param("productId") Integer productId);
    
    // Get related products in same category
    @Query("""
        SELECT p.id, p.seller_id, p.category_id, c.name as category_name,
               p.title, p.description, p.starting_price, p.current_price,
               p.step_price, p.buy_now_price, p.starts_at, p.ends_at,
               p.is_auto_extend, p.auto_extend_seconds, p.status, p.views_count,
               p.bids_count, p.created_at, p.updated_at, u.full_name as seller_name,
               u.positive_reviews as seller_positive_reviews,
               u.negative_reviews as seller_negative_reviews
        FROM products p
        LEFT JOIN categories c ON p.category_id = c.id
        LEFT JOIN users u ON p.seller_id = u.id
        WHERE p.category_id = :categoryId AND p.id != :productId AND p.status = 'active'
        ORDER BY p.created_at DESC
        LIMIT :limit
        """)
    Flux<ProductRowRecord> getRelatedProducts(@Param("categoryId") Integer categoryId, @Param("productId") Integer productId, @Param("limit") int limit);
    
    // Get user's watchlist with pagination
    @Query("""
            SELECT p.id, p.seller_id, p.category_id, c.name as category_name,
               p.title, p.description, p.starting_price, p.current_price,
               p.step_price, p.buy_now_price, p.starts_at, p.ends_at,
               p.is_auto_extend, p.auto_extend_seconds, p.status, p.views_count,
               p.bids_count, p.created_at, p.updated_at, u.full_name as seller_name,
               u.positive_reviews as seller_positive_reviews,
               u.negative_reviews as seller_negative_reviews
        FROM watchlists w
        LEFT JOIN products p ON w.product_id = p.id
        LEFT JOIN categories c ON p.category_id = c.id
        LEFT JOIN users u ON p.seller_id = u.id
        WHERE w.user_id = :userId AND (COALESCE(:status, '') = '' OR p.status = :status)
        ORDER BY w.created_at DESC
        LIMIT :limit OFFSET :offset
        """)
    Flux<ProductRowRecord> getWatchlist(@Param("userId") Integer userId, @Param("status") String status, @Param("limit") int limit, @Param("offset") int offset);

    // Check if product in watchlist
    @Query("SELECT COUNT(*) FROM watchlists WHERE user_id = :userId AND product_id = :productId")
    Mono<Long> isInWatchlist(@Param("userId") Integer userId, @Param("productId") Integer productId);
    
    // Add product to watchlist
    @Query("INSERT INTO watchlists (user_id, product_id, created_at) VALUES (:userId, :productId, CURRENT_TIMESTAMP)")
    Mono<Void> addToWatchlist(@Param("userId") Integer userId, @Param("productId") Integer productId);
    
    // Remove product from watchlist
    @Query("DELETE FROM watchlists WHERE user_id = :userId AND product_id = :productId")
    Mono<Void> removeFromWatchlist(@Param("userId") Integer userId, @Param("productId") Integer productId);
    
    // Get product bids with pagination
    @Query("""
        SELECT b.id, b.product_id, b.bidder_id,
               CONCAT(SUBSTRING(u.email, 1, 3), '***@', SUBSTRING(u.email, LOCATE('@', u.email) + 1)) as bidder_name_masked,
               b.amount, b.is_auto, b.created_at
        FROM bids b
        LEFT JOIN users u ON b.bidder_id = u.id
        WHERE b.product_id = :productId
        ORDER BY b.amount DESC
        LIMIT :limit OFFSET :offset
        """)
    Flux<BidRowRecord> getProductBids(@Param("productId") Integer productId, @Param("limit") int limit, @Param("offset") int offset);
    
    // Count product bids
    @Query("SELECT COUNT(*) FROM bids WHERE product_id = :productId")
    Mono<Integer> countProductBids(@Param("productId") Integer productId);
    
    // Get product questions with pagination
    @Query("""
        SELECT q.id, q.product_id, q.asker_id, u.full_name as asker_name,
               q.question, q.answer, q.answered_by, u2.full_name as answerer_name,
               q.created_at, q.answered_at
        FROM questions q
        LEFT JOIN users u ON q.asker_id = u.id
        LEFT JOIN users u2 ON q.answered_by = u2.id
        WHERE q.product_id = :productId
        ORDER BY q.created_at DESC
        LIMIT :limit OFFSET :offset
        """)
    Flux<QuestionRowRecord> getProductQuestions(@Param("productId") Integer productId, @Param("limit") int limit, @Param("offset") int offset);
    
    // Count product questions
    @Query("SELECT COUNT(*) FROM questions WHERE product_id = :productId")
    Mono<Integer> countProductQuestions(@Param("productId") Integer productId);
    
    // Insert a new question
    @Query("INSERT INTO questions (product_id, asker_id, question, created_at) VALUES (:productId, :askerId, :question, CURRENT_TIMESTAMP)")
    Mono<Void> insertQuestion(@Param("productId") Integer productId, @Param("askerId") Integer askerId, @Param("question") String question);
    
    // Update question with answer
    @Query("UPDATE questions SET answer = :answer, answered_by = :answeredBy, answered_at = CURRENT_TIMESTAMP WHERE id = :questionId")
    Mono<Void> updateQuestionAnswer(@Param("questionId") Integer questionId, @Param("answer") String answer, @Param("answeredBy") Integer answeredBy);
    
    // Insert a new bid
    @Query("INSERT INTO bids (product_id, bidder_id, amount, is_auto, created_at) VALUES (:productId, :bidderId, :amount, :isAuto, CURRENT_TIMESTAMP)")
    Mono<Void> insertBid(@Param("productId") Integer productId, @Param("bidderId") Integer bidderId, @Param("amount") Double amount, @Param("isAuto") Boolean isAuto);
    
    // Update product current price and bid count
    @Query("UPDATE products SET current_price = :currentPrice, bids_count = bids_count + 1, updated_at = CURRENT_TIMESTAMP WHERE id = :productId")
    Mono<Void> updateProductPrice(@Param("productId") Integer productId, @Param("currentPrice") Double currentPrice);
    
    // Update product end time (for auto-extend)
    @Query("UPDATE products SET ends_at = :endsAt, updated_at = CURRENT_TIMESTAMP WHERE id = :productId")
    Mono<Void> updateProductEndTime(@Param("productId") Integer productId, @Param("endsAt") java.time.LocalDateTime endsAt);
    
    // Get banned user IDs for a product
    @Query("SELECT user_id FROM product_bans WHERE product_id = :productId")
    Flux<Integer> getBannedUserIds(@Param("productId") Integer productId);
    
    // Get user's bids with pagination
    @Query("""
        SELECT b.id as bid_id, b.product_id, p.title as product_title,
               pi.url as product_primary_image, b.amount as bid_amount, p.current_price, p.status as product_status,
               CAST(b.is_auto AS UNSIGNED) as is_auto,
               IF(b.amount = (SELECT MAX(amount) FROM bids WHERE product_id = p.id), 1, 0) as is_winning,
               p.status, b.created_at as bid_created_at, p.ends_at as product_ends_at,
               IF(pb.user_id IS NOT NULL, 1, 0) as is_banned
        FROM bids b
        LEFT JOIN products p ON b.product_id = p.id
        LEFT JOIN product_images pi ON p.id = pi.product_id AND pi.is_primary = true
        LEFT JOIN product_bans pb ON pb.product_id = b.product_id AND pb.user_id = b.bidder_id
        WHERE b.bidder_id = :userId
        ORDER BY b.created_at DESC
        LIMIT :limit OFFSET :offset
        """)
    Flux<BidHistoryRowRecord> getMyBids(@Param("userId") Integer userId, @Param("limit") int limit, @Param("offset") int offset);
    
    // Count user's bids
    @Query("SELECT COUNT(*) FROM bids WHERE bidder_id = :userId")
    Mono<Integer> countMyBids(@Param("userId") Integer userId);
    
    // Check if user is the highest bidder
    @Query("""
        SELECT COUNT(*) FROM bids
        WHERE product_id = :productId AND bidder_id = :userId
        AND amount = (SELECT MAX(amount) FROM bids WHERE product_id = :productId)
        """)
    Mono<Long> isHighestBidder(@Param("productId") Integer productId, @Param("userId") Integer userId);
    
    // Get user full name by user ID
    @Query("SELECT full_name FROM users WHERE id = :userId")
    Mono<String> getUserFullName(@Param("userId") Integer userId);

    // Get user email by user ID
    @Query("SELECT email FROM users WHERE id = :userId")
    Mono<String> getUserEmail(@Param("userId") Integer userId);

    // Find user by ID
    @Query("SELECT * FROM users WHERE id = :userId")
    Mono<User> findUserById(@Param("userId") Integer userId);
    
    // Get last bid time for a user on a specific product
    @Query("""
        SELECT created_at
        FROM bids
        WHERE product_id = :productId AND bidder_id = :userId
        ORDER BY created_at DESC
        LIMIT 1
        """)
    Mono<LocalDateTime> getLastBidTimeForUser(@Param("productId") Integer productId, @Param("userId") Integer userId);
    
    // Check if user already has a pending upgrade request
    @Query("""
        SELECT COUNT(*) 
        FROM upgrade_requests 
        WHERE user_id = :userId AND status = 'pending'
        """)
    Mono<Integer> countPendingUpgradeRequests(@Param("userId") Integer userId);
    
    // Insert upgrade request
    @Query("""
        INSERT INTO upgrade_requests (user_id, requested_role, status, created_at) 
        VALUES (:userId, 'seller', 'pending', CURRENT_TIMESTAMP)
        """)
    Mono<Void> insertUpgradeRequest(@Param("userId") Integer userId);
    
    // Get user's role upgrade request
    @Query("""
        SELECT id, user_id, requested_role, status, created_at
        FROM upgrade_requests 
        WHERE user_id = :userId
        """)
    Mono<com.auction.entities.record.UpgradeRequestRecord> getRoleUpgradeRequest(@Param("userId") Integer userId);
    
    /**
     * Get banned products for a bidder with pagination
     * @param biderId the bidder ID
     * @param limit the page size
     * @param offset the offset
     * @return flux of banned products
     */
    @Query("""
        SELECT id, product_id as productId, bidder_id as bidderId, seller_id as sellerId, 
               (SELECT title FROM products WHERE id = product_id) as productTitle,
               (SELECT url FROM product_images WHERE product_id = product_id AND is_primary = true LIMIT 1) as productImage,
               (SELECT full_name FROM users WHERE id = seller_id) as sellerName,
               reason, banned_at as bannedAt, banned_until as bannedUntil
        FROM banned_products
        WHERE bidder_id = :biderId
        ORDER BY banned_at DESC
        LIMIT :limit OFFSET :offset
        """)
    Flux<BannedProductRecord> getBannedProductsByUserId(
        @Param("biderId") Integer biderId,
        @Param("limit") int limit,
        @Param("offset") int offset
    );
    
    /**
     * Count banned products for a bidder
     * @param biderId the bidder ID
     * @return count of banned products
     */
    @Query("""
        SELECT COUNT(*) FROM banned_products
        WHERE bidder_id = :biderId
        """)
    Mono<Integer> countBannedProductsByUserId(@Param("biderId") Integer biderId);
}
