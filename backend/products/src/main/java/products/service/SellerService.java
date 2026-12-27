package products.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.auction.constants.ServiceConstants;
import com.auction.entities.database.Product;
import com.auction.entities.database.User;
import com.auction.entities.record.ImageRowRecord;
import com.auction.utils.ServiceExceptionUtils;
import com.auction.utils.TimeUtils;
import com.auctionplatform.seller.grpc.ListingDetail;
import com.auctionplatform.seller.grpc.OrderDetail;
import com.auctionplatform.seller.grpc.ProductDetailsResponse;
import com.auctionplatform.seller.grpc.ProductSummary;
import com.auctionplatform.seller.grpc.Review;

import products.repository.OrderRepository;
import products.repository.ProductRepository;
import products.repository.ReviewRepository;
import products.repository.SellerRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Service
public class SellerService {
    private static final Logger log = LoggerFactory.getLogger(SellerService.class);
    private final SellerRepository sellerRepository;
    private final ProductRepository productRepository;
    private final OrderRepository orderRepository;
    private final ReviewRepository reviewRepository;
    private final AuctionService auctionService;
    private final AuctionMails mails;

    public SellerService(SellerRepository sellerRepository, ProductRepository productRepository, 
                        OrderRepository orderRepository, ReviewRepository reviewRepository,
                        AuctionService auctionService, AuctionMails mails) {
        this.sellerRepository = sellerRepository;
        this.productRepository = productRepository;
        this.orderRepository = orderRepository;
        this.reviewRepository = reviewRepository;
        this.auctionService = auctionService;
        this.mails = mails;
    }

    // ============================================================================
    // DASHBOARD / PROFILE
    // ============================================================================

    /**
     * Get seller ratings and reviews
     */
    public Mono<RatingsResult> getSellerRatings(int sellerId, int page, int pageSize) {
        int offset = (page - 1) * pageSize;
        
        return Mono.zip(
            // Get total count
            productRepository.findUserById(sellerId),
            reviewRepository.findByToUserIdOrderByCreatedAtDesc(sellerId)
                .skip(offset)
                .take(pageSize)
                .flatMap(review -> {
                    // Get username for from_user_id
                    Mono<String> userNameMono = productRepository.getUserFullName(review.getFromUserId())
                        .defaultIfEmpty("User #" + review.getFromUserId());
                    
                    return userNameMono.map(userName -> Review.newBuilder()
                        .setId(review.getId())
                        .setFromUserId(review.getFromUserId())
                        .setFromUserName(userName)
                        .setComment(review.getComment() != null ? review.getComment() : "")
                        .setCreatedAt(TimeUtils.toEpochSecond(review.getCreatedAt()) * 1000 + "")
                        .build());
                })
                .collectList()
        ).map(tuple -> {
            User seller = tuple.getT1();
            List<Review> reviews = tuple.getT2();
            return new RatingsResult(
                seller.getPositiveReviews(),
                seller.getNegativeReviews(),
                reviews,
                seller.getPositiveReviews() + seller.getNegativeReviews()
            );
        });
    }

    /**
     * Get active listings for seller
     */
    public Mono<ProductListResult> getActiveListings(int sellerId, int page, int pageSize) {
        int offset = (page - 1) * pageSize;
        
        return Mono.zip(
            sellerRepository.findActiveListingsBySellerId(sellerId, pageSize, offset)
                .flatMap(product -> 
                    productRepository.getProductImages(product.getId())
                        .next()
                        .map(ImageRowRecord::url)
                        .defaultIfEmpty("")
                        .map(primaryImageUrl -> mapToProductSummary(product, primaryImageUrl))
                )
                .collectList(),
            sellerRepository.countActiveListingsBySellerId(sellerId)
        ).map(tuple -> new ProductListResult(
            tuple.getT1(),
            tuple.getT2().intValue(),
            page,
            pageSize
        ));
    }

    /**
     * Get products where winner has been determined
     */
    public Mono<ProductListResult> getWinnerItems(int sellerId, int page, int pageSize) {
        int offset = (page - 1) * pageSize;
        
        return Mono.zip(
            sellerRepository.findWinnerItemsBySellerId(sellerId, pageSize, offset)
                .flatMap(product -> 
                    productRepository.getProductImages(product.getId())
                        .next()
                        .map(ImageRowRecord::url)
                        .defaultIfEmpty("")
                        .map(primaryImageUrl -> mapToProductSummary(product, primaryImageUrl))
                )
                .collectList(),
            sellerRepository.countWinnerItemsBySellerId(sellerId)
        ).map(tuple -> new ProductListResult(
            tuple.getT1(),
            tuple.getT2().intValue(),
            page,
            pageSize
        ));
    }

    // ============================================================================
    // CREATE AUCTION LISTING
    // ============================================================================

    /**
     * Create new auction listing
     */
    @Transactional
    public Mono<CreateListingResult> createAuctionListing(CreateListingRequest request) {
        Product product = new Product();
        product.setSellerId(request.sellerId());
        product.setTitle(request.title());
        product.setDescription(HtmlSanitizer.sanitize(request.description()));
        product.setCategoryId(request.categoryId());
        product.setStartingPrice(BigDecimal.valueOf(request.startingPrice()));
        product.setCurrentPrice(BigDecimal.valueOf(request.startingPrice()));
        product.setStepPrice(BigDecimal.valueOf(request.stepPrice()));
        product.setBuyNowPrice(BigDecimal.valueOf(request.buyNowPrice()));
        product.setStartsAt(request.startsAt());
        product.setEndsAt(request.endsAt());
        product.setIsAutoExtend(request.isAutoExtend());
        product.setAutoExtendSeconds(request.autoExtendSeconds());
        product.setStatus(ServiceConstants.PRODUCT_STATUS_ACTIVE);
        
        return sellerRepository.save(product)
            .flatMap(saved -> {
                // Save product images if provided
                if (request.imageUrls() != null && !request.imageUrls().isEmpty()) {
                    return Flux.fromIterable(request.imageUrls())
                        .index()
                        .flatMap(tuple -> {
                            int index = tuple.getT1().intValue();
                            String url = tuple.getT2();
                            boolean isPrimary = (index == 0); // First image is primary
                            return sellerRepository.insertProductImage(saved.getId(), url, isPrimary);
                        })
                        .then(Mono.just(saved));
                } else {
                    return Mono.just(saved);
                }
            })
            .map(saved -> new CreateListingResult(saved.getId(), "Auction listing created successfully"));
    }
    
    // ============================================================================
    // PRODUCT DETAIL (OWNER VIEW)
    // ============================================================================

    /**
     * Get product details for seller (owner view)
     */
    public Mono<ProductDetailsResponse> getProductDetails(int productId, int sellerId) {
        return sellerRepository.findByIdAndSellerId(productId, sellerId)
            .map(product -> {
                boolean hasLeader = product.getHighestBidderId() != null;
                return ProductDetailsResponse.newBuilder()
                    .setId(product.getId())
                    .setTitle(product.getTitle())
                    .setDescription(product.getDescription() != null ? product.getDescription() : "")
                    .setCategoryId(product.getCategoryId())
                    .setStartingPrice(product.getStartingPrice().doubleValue())
                    .setCurrentPrice(product.getCurrentPrice().doubleValue())
                    .setStepPrice(product.getStepPrice().doubleValue())
                    .setBuyNowPrice(product.getBuyNowPrice() != null ? product.getBuyNowPrice().doubleValue() : 0)
                    .setStartsAt(TimeUtils.toEpochSecond(product.getStartsAt()) * 1000 + "")
                    .setEndsAt(TimeUtils.toEpochSecond(product.getEndsAt()) * 1000 + "")
                    .setIsAutoExtend(product.getIsAutoExtend())
                    .setAutoExtendSeconds(product.getAutoExtendSeconds())
                    .setStatus(product.getStatus())
                    .setViewsCount(product.getViewsCount())
                    .setBidsCount(product.getBidsCount())
                    .setHighestBidderId(hasLeader ? product.getHighestBidderId() : 0)
                    // The leader's maximum is secret; the seller only gets the public price
                    .setHighestBidAmount(hasLeader ? product.getCurrentPrice().doubleValue() : 0)
                    .setCreatedAt(TimeUtils.toEpochSecond(product.getCreatedAt()) * 1000 + "")
                    .setUpdatedAt(TimeUtils.toEpochSecond(product.getUpdatedAt()) * 1000 + "")
                    .build();
            });
    }

    /**
     * Append additional description to product
     */
    @Transactional
    public Mono<String> appendProductDescription(int productId, int sellerId, String additionalDescription) {
        return sellerRepository.findByIdAndSellerId(productId, sellerId)
            .flatMap(product -> {
                String currentDesc = product.getDescription() != null ? product.getDescription() : "";
                String addition = HtmlSanitizer.sanitize(additionalDescription);
                String newDesc = currentDesc + "\n\n" + addition;
                
                return sellerRepository.updateProductDescription(productId, sellerId, newDesc)
                    .then(sellerRepository.findDistinctBiddersByProductId(productId)
                        .concatMap(bidderId -> mails.descriptionChanged(product, bidderId, addition))
                        .then()
                    )
                    .thenReturn(newDesc);
            });
    }
    
    // ============================================================================
    // LISTINGS MANAGEMENT
    // ============================================================================

    /**
     * Get listings with filter
     */
    public Mono<ListingsResult> getListings(int sellerId, String filter, int page, int pageSize) {
        int offset = (page - 1) * pageSize;
        
        return Mono.zip(
            sellerRepository.findListingsBySellerIdWithFilter(sellerId, filter, pageSize, offset)
                .flatMap(product -> 
                    productRepository.getProductImages(product.getId())
                        .next()
                        .map(ImageRowRecord::url)
                        .defaultIfEmpty("")
                        .map(primaryImageUrl -> mapToListingDetail(product, primaryImageUrl))
                )
                .collectList(),
            sellerRepository.countListingsBySellerIdWithFilter(sellerId, filter)
        ).map(tuple -> new ListingsResult(
            tuple.getT1(),
            tuple.getT2().intValue(),
            page,
            pageSize
        ));
    }

    // ============================================================================
    // ORDER MANAGEMENT
    // ============================================================================

    /**
     * Get seller's orders with status filter and pagination
     */
    public Mono<OrdersResult> getOrders(int sellerId, String statusFilter, int page, int pageSize) {
        int offset = (page - 1) * pageSize;
        
        log.info("Getting orders for sellerId={}, statusFilter={}, page={}, pageSize={}, offset={}", 
            sellerId, statusFilter, page, pageSize, offset);
        
        return Mono.zip(
            orderRepository.findOrdersBySellerId(sellerId, statusFilter, pageSize, offset)
                .flatMap(order -> {
                    log.debug("Found order: id={}, productId={}, buyerId={}, amount={}, status={}", 
                        order.getId(), order.getProductId(), order.getBuyerId(), order.getAmount(), order.getStatus());
                    
                    // Fetch product title
                    Mono<String> productTitleMono = productRepository.findById(order.getProductId())
                        .map(Product::getTitle)
                        .defaultIfEmpty("Unknown Product");
                    
                    // Fetch buyer name from users table
                    Mono<String> buyerNameMono = productRepository.getUserFullName(order.getBuyerId())
                        .defaultIfEmpty("Buyer #" + order.getBuyerId());
                    
                    return Mono.zip(productTitleMono, buyerNameMono)
                        .map(tuple -> {
                            String productTitle = tuple.getT1();
                            String buyerName = tuple.getT2();
                            return mapOrderToOrderDetail(order, productTitle, buyerName);
                        });
                })
                .collectList()
                .doOnNext(orders -> log.info("Collected {} orders", orders.size())),
            orderRepository.countOrdersBySellerId(sellerId, statusFilter)
                .doOnNext(count -> log.info("Total orders count: {}", count))
                .defaultIfEmpty(0)
        ).map(tuple -> {
            var orders = tuple.getT1();
            var totalCount = tuple.getT2();
            log.info("Returning OrdersResult: orders={}, totalCount={}, page={}, pageSize={}", 
                orders.size(), totalCount, page, pageSize);
            return new OrdersResult(orders, totalCount, page, pageSize);
        })
        .doOnError(e -> log.error("Error getting orders: {}", e.getMessage(), e));
    }
    
    private OrderDetail mapOrderToOrderDetail(com.auction.entities.database.Order order, String productTitle, String buyerName) {
        return OrderDetail.newBuilder()
            .setId(order.getId() != null ? order.getId() : 0)
            .setProductId(order.getProductId() != null ? order.getProductId() : 0)
            .setProductTitle(productTitle != null ? productTitle : "")
            .setBuyerId(order.getBuyerId() != null ? order.getBuyerId() : 0)
            .setBuyerName(buyerName != null ? buyerName : "")
            .setAmount(order.getAmount() != null ? order.getAmount().doubleValue() : 0)
            .setStatus(order.getStatus() != null ? order.getStatus() : "")
            .setPaymentMethod(order.getPaymentMethod() != null ? order.getPaymentMethod() : "")
            .setPaymentStatus(order.getPaymentStatus() != null ? order.getPaymentStatus() : "pending")
            .setCreatedAt(order.getCreatedAt() != null ? TimeUtils.toEpochSecond(order.getCreatedAt()) * 1000 + "" : "")
            .setUpdatedAt(order.getUpdatedAt() != null ? TimeUtils.toEpochSecond(order.getUpdatedAt()) * 1000 + "" : "")
            .build();
    }
    
    @Transactional
    public Mono<OrderDetail> updateOrderStatus(int sellerId, int orderId, String status) {
        log.info("Updating order status - sellerId: {}, orderId: {}, status: {}", sellerId, orderId, status);

        // Validate status - normalize to lowercase for comparison
        String normalizedStatus = status.trim().toLowerCase();
        if (!ServiceConstants.VALID_ORDER_STATUSES.contains(normalizedStatus)) {
            log.warn("Invalid status provided: {}. Valid statuses: {}", status, ServiceConstants.VALID_ORDER_STATUSES);
            return ServiceExceptionUtils.invalidStatus(status, ServiceConstants.VALID_ORDER_STATUSES);
        }

        // Use normalized status for database update
        String statusToUpdate = normalizedStatus;

        return orderRepository.findByIdForUpdate(orderId)
            .switchIfEmpty(ServiceExceptionUtils.orderNotFound(orderId))
            .flatMap(order -> {
                // Verify seller owns the product
                return productRepository.findById(order.getProductId())
                    .switchIfEmpty(ServiceExceptionUtils.productNotFound(order.getProductId()))
                    .flatMap(product -> {
                        if (!product.getSellerId().equals(sellerId)) {
                            log.warn("Seller {} is not authorized to update order {} (product seller: {})",
                                sellerId, orderId, product.getSellerId());
                            return ServiceExceptionUtils.unauthorizedAccess();
                        }
                        
                        String refusal = OrderFlow.refusal(order.getStatus(), statusToUpdate, order.getPaymentStatus());
                        if (refusal != null) {
                            return ServiceExceptionUtils.customStateError(refusal);
                        }

                        return orderRepository.updateOrderStatus(orderId, statusToUpdate)
                            .then(orderRepository.findById(orderId))
                            .flatMap(updatedOrder -> {
                                // Fetch product title and buyer name
                                Mono<String> productTitleMono = productRepository.findById(updatedOrder.getProductId())
                                    .map(Product::getTitle)
                                    .defaultIfEmpty("Unknown Product");
                                
                                Mono<String> buyerNameMono = productRepository.getUserFullName(updatedOrder.getBuyerId())
                                    .defaultIfEmpty("Buyer #" + updatedOrder.getBuyerId());
                                
                                return Mono.zip(productTitleMono, buyerNameMono)
                                    .map(tuple -> mapOrderToOrderDetail(updatedOrder, tuple.getT1(), tuple.getT2()));
                            });
                    });
            })
            .doOnError(e -> log.error("Error updating order status - sellerId: {}, orderId: {}, error: {}", 
                sellerId, orderId, e.getMessage(), e));
    }

    // ============================================================================
    // HELPER METHODS
    // ============================================================================

    private ProductSummary mapToProductSummary(Product product, String primaryImageUrl) {
        return ProductSummary.newBuilder()
            .setId(product.getId())
            .setTitle(product.getTitle())
            .setCurrentPrice(product.getCurrentPrice().doubleValue())
            .setStatus(product.getStatus())
            .setViewsCount(product.getViewsCount())
            .setBidsCount(product.getBidsCount())
            .setEndsAt(TimeUtils.toEpochSecond(product.getEndsAt()) * 1000 + "")
            .setPrimaryImageUrl(primaryImageUrl != null ? primaryImageUrl : "")
            .build();
    }

    private ListingDetail mapToListingDetail(Product product, String primaryImageUrl) {
        return ListingDetail.newBuilder()
            .setId(product.getId())
            .setTitle(product.getTitle())
            .setStatus(product.getStatus())
            .setCurrentPrice(product.getCurrentPrice().doubleValue())
            .setBidsCount(product.getBidsCount())
            .setEndsAt(TimeUtils.toEpochSecond(product.getEndsAt()) * 1000 + "")
            .setIsAutoExtend(product.getIsAutoExtend())
            .setAutoExtendSeconds(product.getAutoExtendSeconds())
            .setPrimaryImageUrl(primaryImageUrl != null ? primaryImageUrl : "")
            .build();
    }

    /**
     * Answer a question on a product
     */
    public Mono<String> answerQuestion(int questionId, int sellerId, String answer) {
        log.info("Seller {} answering question {}", sellerId, questionId);
        return productRepository.updateQuestionAnswer(questionId, answer, sellerId)
            .filter(updated -> updated > 0)
            .switchIfEmpty(ServiceExceptionUtils.customError("There is no such question on your products"))
            .thenReturn("Question answered successfully")
            .doOnSuccess(result -> log.info("Question {} answered successfully by seller {}", questionId, sellerId))
            .doOnError(e -> log.error("Error answering question {}: {}", questionId, e.getMessage(), e));
    }

    /**
     * Reject (ban) a bidder from a specific product
     */
    public Mono<String> rejectBidder(int productId, int sellerId, int bidderId, String reason) {
        return auctionService.banBidder(productId, sellerId, bidderId, reason)
            .thenReturn("Bidder rejected successfully");
    }

    // ============================================================================
    // RESULT RECORDS
    // ============================================================================

    public record ProductListResult(
        List<ProductSummary> products,
        int totalCount,
        int page,
        int pageSize
    ) {}

    public record CreateListingResult(
        int productId,
        String message
    ) {}

    public record ListingsResult(
        List<ListingDetail> listings,
        int totalCount,
        int page,
        int pageSize
    ) {}

    public record OrdersResult(
        List<OrderDetail> orders,
        int totalCount,
        int page,
        int pageSize
    ) {}

    public record RatingsResult(
        int positiveReviews,
        int negativeReviews,
        List<Review> reviews,
        int totalCount
    ) {}

    public record CreateListingRequest(
            int sellerId,
            String title,
            String description,
            int categoryId,
            double startingPrice,
            double stepPrice,
            double buyNowPrice,
            LocalDateTime startsAt,
            LocalDateTime endsAt,
            boolean isAutoExtend,
            int autoExtendSeconds,
            List<String> imageUrls
    ) {}
}
