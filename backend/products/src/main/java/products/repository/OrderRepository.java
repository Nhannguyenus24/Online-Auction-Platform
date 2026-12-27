package products.repository;

import java.math.BigDecimal;

import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.auction.entities.database.Order;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Repository
public interface OrderRepository extends R2dbcRepository<Order, Integer> {

    @Query("""
        INSERT INTO orders (product_id, buyer_id, seller_id, amount, status, created_at, updated_at)
        VALUES (:productId, :buyerId, :sellerId, :amount, 'pending', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
        """)
    Mono<Void> createOrder(
        @Param("productId") Integer productId,
        @Param("buyerId") Integer buyerId,
        @Param("sellerId") Integer sellerId,
        @Param("amount") BigDecimal amount
    );

    /**
     * Find orders by seller ID with pagination and status filter
     * @param sellerId the seller ID
     * @param statusFilter the status filter (pending, completed, cancelled, all)
     * @param limit the page size
     * @param offset the offset
     * @return list of orders
     */
    @Query("""
        SELECT * FROM orders
        WHERE seller_id = :sellerId
          AND (:statusFilter = 'all' OR status = :statusFilter)
        ORDER BY created_at DESC
        LIMIT :limit OFFSET :offset
        """)
    Flux<Order> findOrdersBySellerId(
        @Param("sellerId") Integer sellerId,
        @Param("statusFilter") String statusFilter,
        @Param("limit") int limit,
        @Param("offset") int offset
    );
    
    /**
     * Find orders by buyer ID with pagination and status filter
     * @param buyerId the buyer ID
     * @param statusFilter the status filter (pending, completed, cancelled, all)
     * @param limit the page size
     * @param offset the offset
     * @return list of orders
     */
    @Query("""
        SELECT o.*, p.title as product_title, p.id as product_id, 
               pi.url as product_image, u.full_name as seller_name
        FROM orders o
        JOIN products p ON o.product_id = p.id
        LEFT JOIN product_images pi ON p.id = pi.product_id AND pi.is_primary = true
        JOIN users u ON o.seller_id = u.id
        WHERE o.buyer_id = :buyerId
          AND (:statusFilter = 'all' OR o.status = :statusFilter)
        ORDER BY o.created_at DESC
        LIMIT :limit OFFSET :offset
        """)
    Flux<Order> findOrdersByBuyerId(
        @Param("buyerId") Integer buyerId,
        @Param("statusFilter") String statusFilter,
        @Param("limit") int limit,
        @Param("offset") int offset
    );
    
    /**
     * Count orders by seller ID with status filter
     * @param sellerId the seller ID
     * @param statusFilter the status filter (pending, completed, cancelled, all)
     * @return the count
     */
    @Query("""
        SELECT COUNT(*) FROM orders
        WHERE seller_id = :sellerId
          AND (:statusFilter = 'all' OR status = :statusFilter)
        """)
    Mono<Integer> countOrdersBySellerId(
        @Param("sellerId") Integer sellerId,
        @Param("statusFilter") String statusFilter
    );
    
    /**
     * Count orders by buyer ID with status filter
     * @param buyerId the buyer ID
     * @param statusFilter the status filter (pending, completed, cancelled, all)
     * @return the count
     */
    @Query("""
        SELECT COUNT(*) FROM orders
        WHERE buyer_id = :buyerId
          AND (:statusFilter = 'all' OR status = :statusFilter)
        """)
    Mono<Integer> countOrdersByBuyerId(
        @Param("buyerId") Integer buyerId,
        @Param("statusFilter") String statusFilter
    );
    
    /**
     * Update order status by order ID
     * @param orderId the order ID
     * @param status the new status
     * @return void
     */
    @Query("""
        UPDATE orders
        SET status = :status, updated_at = CURRENT_TIMESTAMP
        WHERE id = :orderId
        """)
    Mono<Void> updateOrderStatus(
        @Param("orderId") Integer orderId,
        @Param("status") String status
    );
    
    /**
     * Update order with Stripe payment intent ID and payment status
     * @param orderId the order ID
     * @param stripePaymentIntentId the Stripe payment intent ID
     * @param paymentStatus the payment status (pending, completed, failed)
     * @return void
     */
    @Query("""
        UPDATE orders
        SET stripe_payment_intent_id = :stripePaymentIntentId,
            payment_status = :paymentStatus,
            payment_attempted_at = CURRENT_TIMESTAMP,
            updated_at = CURRENT_TIMESTAMP
        WHERE id = :orderId
        """)
    Mono<Void> updateOrderPaymentIntent(
        @Param("orderId") Integer orderId,
        @Param("stripePaymentIntentId") String stripePaymentIntentId,
        @Param("paymentStatus") String paymentStatus
    );
    
    /**
     * Update order with Stripe payment intent ID, payment status, and shipping address
     * @param orderId the order ID
     * @param stripePaymentIntentId the Stripe payment intent ID
     * @param paymentStatus the payment status (pending, completed, failed)
     * @param shippingAddress the shipping address (optional)
     * @return void
     */
    @Query("""
        UPDATE orders
        SET stripe_payment_intent_id = :stripePaymentIntentId,
            payment_status = :paymentStatus,
            payment_attempted_at = CURRENT_TIMESTAMP,
            shipping_address = COALESCE(:shippingAddress, shipping_address),
            updated_at = CURRENT_TIMESTAMP
        WHERE id = :orderId
        """)
    Mono<Void> updateOrderPaymentIntentWithShipping(
        @Param("orderId") Integer orderId,
        @Param("stripePaymentIntentId") String stripePaymentIntentId,
        @Param("paymentStatus") String paymentStatus,
        @Param("shippingAddress") String shippingAddress
    );
    
    /**
     * Confirm payment and update payment status to completed
     * @param orderId the order ID
     * @param paymentIntentId the Stripe Payment Intent ID
     * @return void
     */
    @Query("""
        UPDATE orders
        SET payment_status = 'completed',
            payment_completed_at = CURRENT_TIMESTAMP,
            updated_at = CURRENT_TIMESTAMP
        WHERE id = :orderId
          AND stripe_payment_intent_id = :paymentIntentId
        """)
    Mono<Void> confirmPayment(
        @Param("orderId") Integer orderId,
        @Param("paymentIntentId") String paymentIntentId
    );
    
    /**
     * Find order by ID
     * @param orderId the order ID
     * @return the order
     */
    Mono<Order> findById(Integer orderId);

    /** For changing an order: paying and cancelling it at the same time must not both succeed. */
    @Query("SELECT * FROM orders WHERE id = :orderId FOR UPDATE")
    Mono<Order> findByIdForUpdate(@Param("orderId") Integer orderId);
    
    /** Id generated by the last insert of this transaction's connection. */
    @Query("SELECT LAST_INSERT_ID()")
    Mono<Integer> lastInsertId();
}
