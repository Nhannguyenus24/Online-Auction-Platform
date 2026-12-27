package products.service;

import java.math.BigDecimal;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import com.auction.entities.database.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.auction.constants.ServiceConstants;
import com.auction.entities.record.BidHistoryRowRecord;
import com.auction.entities.record.BidRowRecord;
import com.auction.entities.record.ImageRowRecord;
import com.auction.entities.record.ProductDetailsRecord;
import com.auction.entities.record.ProductRowRecord;
import com.auction.entities.record.QuestionRowRecord;
import com.auction.proto.user.BannedProduct;
import com.auction.proto.user.Bid;
import com.auction.proto.user.BidHistoryItem;
import com.auction.proto.user.OrderDetail;
import com.auction.proto.user.OrderItem;
import com.auction.proto.user.PageInfo;
import com.auction.proto.user.Product;
import com.auction.proto.user.ProductImage;
import com.auction.proto.user.Question;
import com.auction.proto.user.SellerInfo;
import com.auction.proto.user.UserNotification;
import com.auction.utils.ServiceExceptionUtils;
import com.auction.utils.TimeUtils;

import products.repository.ProductRepository;
import products.repository.ProxyBidRepository;
import products.repository.ReviewRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

@Service
public class BidderService {
    private static final Logger log = LoggerFactory.getLogger(BidderService.class);
    
    private final ProductRepository productRepository;
    private final ProxyBidRepository proxyBidRepository;
    private final products.repository.OrderRepository orderRepository;
    private final products.repository.NotificationRepository notificationRepository;
    private final ReviewRepository reviewRepository;

    public BidderService(ProductRepository productRepository,
                        ProxyBidRepository proxyBidRepository,
                        products.repository.OrderRepository orderRepository,
                        products.repository.NotificationRepository notificationRepository,
                        ReviewRepository reviewRepository) {
        this.productRepository = productRepository;
        this.proxyBidRepository = proxyBidRepository;
        this.orderRepository = orderRepository;
        this.notificationRepository = notificationRepository;
        this.reviewRepository = reviewRepository;
    }

    public Mono<Product> getProductDetails(int productId, int userId) {
        log.info("Getting product details for productId={}, userId={}", productId, userId);
        return productRepository.getProductDetailsForBidder(productId)
            .doOnNext(dto -> log.debug("Found product dto: id={}, title={}", dto.id(), dto.title()))
                .publishOn(Schedulers.boundedElastic())
            .doOnSuccess(dto -> {
                if (dto != null) {
                    productRepository.incrementViewCount(productId).subscribe();
                    log.debug("Incremented view count for product {}", productId);
                }
            })
            .switchIfEmpty(Mono.defer(() -> {
                log.warn("Product not found with id: {}", productId);
                return ServiceExceptionUtils.productNotFound(productId);
            }))
            .flatMap(productDto ->
                Mono.zip(
                    productRepository.getProductImages(productId)
                        .map(this::mapToProductImage)
                        .collectList()
                        .doOnNext(images -> log.debug("Found {} images for product {}", images.size(), productId)),
                    productRepository.isInWatchlist(userId, productId)
                        .doOnNext(count -> log.debug("Watchlist check for user {}: {}", userId, count)),
                    proxyBidRepository.findMaximum(productId, userId).defaultIfEmpty(BigDecimal.ZERO),
                    productRepository.getProductQuestions(productId, 10, 0)
                        .map(this::mapDtoToQuestion)
                        .collectList()
                        .doOnNext(questions -> log.debug("Found {} questions for product {}", questions.size(), productId))
                ).map(tuple -> {
                    var images = tuple.getT1();
                    var isInWatchlistCount = tuple.getT2();
                    double ownMaximum = tuple.getT3().doubleValue();
                    var questions = tuple.getT4();
                    
                    boolean isInWatchlist = isInWatchlistCount > 0;
                    boolean isHighestBidder = Integer.valueOf(userId).equals(productDto.highestBidderId());
                    log.info("Successfully built product details for productId={}: images={}, inWatchlist={}, isHighestBidder={}, questions={}", 
                        productId, images.size(), isInWatchlist, isHighestBidder, questions.size());
                    return mapDtoToProductWithUserData(productDto, images, questions, isInWatchlist, isHighestBidder, ownMaximum);
                })
            )
            .doOnError(e -> log.error("Error getting product details for productId={}: {}", productId, e.getMessage(), e));
    }

    public Flux<Product> getRelatedProducts(int productId, int limit) {
        return productRepository.findById(productId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Product not found with id: " + productId)))
                .flatMapMany(product ->
                        productRepository.getRelatedProducts(
                                        product.getCategoryId(),
                                        productId,
                                        limit
                                )
                                .flatMap(dto ->
                                        productRepository.getProductImages(dto.id())
                                                .map(this::mapToProductImage)
                                                .collectList()
                                                .map(images -> mapRowToProductWithImages(dto, images))
                                )
                );
    }

    public Mono<Integer> addToWatchlist(int productId, int userId) {
        return productRepository.addToWatchlist(userId, productId)
                .thenReturn(1);
    }

    public Mono<String> removeFromWatchlist(int productId, int userId) {
        return productRepository.removeFromWatchlist(userId, productId)
                .thenReturn("Removed from watchlist");
    }

    public Mono<WatchlistResult> getWatchlist(int userId, int page, int limit, String status) {
        int offset = (page - 1) * limit;
        return productRepository.getWatchlist(
                        userId,
                        status.isEmpty() ? null : status,
                        limit,
                        offset
                )
                .collectList()
                .flatMap(productDtos -> {
                    int totalCount = productDtos.size();
                    
                    return Flux.fromIterable(productDtos)
                            .flatMap(productRowDto ->
                                    productRepository.getProductImages(productRowDto.id())
                                            .map(this::mapToProductImage)
                                            .collectList()
                                            .map(images -> mapRowToProductWithImages(productRowDto, images))
                            )
                            .collectList()
                            .map(products -> {
                                var pageInfo = PageInfo.newBuilder()
                                        .setCurrentPage(page)
                                        .setPageSize(limit)
                                        .setTotalItems(totalCount)
                                        .setTotalPages((totalCount + limit - 1) / limit)
                                        .setHasNext(page * limit < totalCount)
                                        .setHasPrevious(page > 1)
                                        .build();
                                
                                return new WatchlistResult(products, pageInfo);
                            });
                });
    }

    public Mono<QuestionResult> askQuestion(int productId, int userId, String question) {
        log.info("User {} asking question on product {}", userId, productId);
        return productRepository.insertQuestion(productId, userId, question)
            .then(Mono.defer(() -> {
                long createdAt = System.currentTimeMillis() / 1000;
                log.info("Question added successfully for product {} by user {}", productId, userId);
                return Mono.just(new QuestionResult(0, createdAt));
            }))
            .doOnError(e -> log.error("Error adding question for product {}: {}", productId, e.getMessage(), e));
    }

    public Mono<QuestionsResult> getProductQuestions(int productId, int page, int limit) {
        int offset = (page - 1) * limit;
        
        return Mono.zip(
            productRepository.getProductQuestions(productId, limit, offset)
                .collectList(),
            productRepository.countProductQuestions(productId)
        ).map(tuple -> {
            var questionDtos = tuple.getT1();
            int totalCount = tuple.getT2();
            
            var questions = questionDtos.stream()
                .map(this::mapDtoToQuestion)
                .toList();
            
            var pageInfo = PageInfo.newBuilder()
                .setCurrentPage(page)
                .setPageSize(limit)
                .setTotalItems(totalCount)
                .setTotalPages((totalCount + limit - 1) / limit)
                .setHasNext(page * limit < totalCount)
                .setHasPrevious(page > 1)
                .build();
            
            return new QuestionsResult(questions, pageInfo);
        });
    }

    public Mono<BidsResult> getProductBids(int productId, int userId, int page, int limit) {
        int offset = (page - 1) * limit;
        
        return Mono.zip(
            productRepository.getProductBids(productId, limit, offset)
                .collectList(),
            productRepository.countProductBids(productId),
            productRepository.findById(productId).switchIfEmpty(ServiceExceptionUtils.productNotFound(productId))
        ).map(tuple -> {
            var bidDtos = tuple.getT1();
            int totalCount = tuple.getT2();
            
            var bids = bidDtos.stream()
                .map(dto -> mapDtoToBid(dto, tuple.getT3(), userId))
                .toList();
            
            var pageInfo = PageInfo.newBuilder()
                .setCurrentPage(page)
                .setPageSize(limit)
                .setTotalItems(totalCount)
                .setTotalPages((totalCount + limit - 1) / limit)
                .setHasNext(page * limit < totalCount)
                .setHasPrevious(page > 1)
                .build();
            
            return new BidsResult(bids, pageInfo);
        });
    }

    public Mono<MyBidsResult> getMyBids(int userId, int page, int limit, String filter) {
        int offset = (page - 1) * limit;
        
        return Mono.zip(
            productRepository.getMyBids(userId, limit, offset)
                .collectList(),
            productRepository.countMyBids(userId)
        ).map(tuple -> {
            var bidHistoryDtos = tuple.getT1();
            int totalCount = tuple.getT2();
            
            var bids = bidHistoryDtos.stream()
                .map(this::mapDtoToBidHistoryItem)
                .toList();
            
            var pageInfo = PageInfo.newBuilder()
                .setCurrentPage(page)
                .setPageSize(limit)
                .setTotalItems(totalCount)
                .setTotalPages((totalCount + limit - 1) / limit)
                .setHasNext(page * limit < totalCount)
                .setHasPrevious(page > 1)
                .build();
            
            return new MyBidsResult(bids, pageInfo);
        });
    }
    
    // Helper mapping methods
    private Product mapRowToProductWithImages(ProductRowRecord dto, List<ProductImage> images) {
        return Product.newBuilder()
                .setId(dto.id())
                .setSellerId(dto.sellerId())
                .setCategoryId(dto.categoryId())
                .setCategoryName(dto.categoryName())
                .setTitle(dto.title())
                .setDescription(dto.description())
                .setStartingPrice(dto.startingPrice())
                .setCurrentPrice(dto.currentPrice())
                .setStepPrice(dto.stepPrice())
                .setBuyNowPrice(dto.buyNowPrice())
                .setStartsAt(dto.startsAt().toEpochSecond())
                .setEndsAt(dto.endsAt().toEpochSecond())
                .setCreatedAt(dto.createdAt().toEpochSecond())
                .setUpdatedAt(dto.updatedAt().toEpochSecond())
                .setIsAutoExtend(dto.isAutoExtend())
                .setAutoExtendSeconds(dto.autoExtendSeconds())
                .setStatus(dto.status())
                .setViewsCount(dto.viewsCount())
                .setBidsCount(dto.bidsCount())
                .addAllImages(images)
                .build();
    }
    
    private Product mapDtoToProductWithUserData(ProductDetailsRecord dto, List<ProductImage> images,
                                                 List<Question> questions, boolean isInWatchlist, 
                                                 boolean isHighestBidder, double userMaxAutoBid) {
        Product.Builder productBuilder = Product.newBuilder()
            .setId(dto.id())
            .setSellerId(dto.sellerId())
            .setCategoryId(dto.categoryId())
            .setCategoryName(dto.categoryName())
            .setTitle(dto.title())
            .setDescription(dto.description())
            .setStartingPrice(dto.startingPrice())
            .setCurrentPrice(dto.currentPrice())
            .setStepPrice(dto.stepPrice())
            .setBuyNowPrice(dto.buyNowPrice())
            .setStartsAt(TimeUtils.toEpochSecond(dto.startsAt()))
            .setEndsAt(TimeUtils.toEpochSecond(dto.endsAt()))
            .setCreatedAt(TimeUtils.toEpochSecond(dto.createdAt()))
            .setUpdatedAt(TimeUtils.toEpochSecond(dto.updatedAt()))
            .setIsAutoExtend(dto.isAutoExtend())
            .setAutoExtendSeconds(dto.autoExtendSeconds())
            .setStatus(dto.status())
            .setViewsCount(dto.viewsCount())
            .setBidsCount(dto.bidsCount())
            .addAllImages(images)
            .addAllQuestions(questions)
            .setIsInWatchlist(isInWatchlist)
            .setIsUserHighestBidder(isHighestBidder)
            .setUserMaxAutoBid(userMaxAutoBid)
            .setNextMinBid(PriceCalculator.minimumBid(
                new PriceCalculator.Standing(dto.highestBidderId(), BigDecimal.valueOf(dto.currentPrice())),
                BigDecimal.valueOf(dto.stepPrice())).doubleValue());
        
        // Map seller info if available
        if (dto.sellerName() != null) {
            SellerInfo sellerInfo = SellerInfo.newBuilder()
                .setId(dto.sellerId())
                .setFullName(dto.sellerName())
                .setEmail(dto.sellerEmail() != null ? dto.sellerEmail() : "")
                .setPositiveReviews(dto.sellerPositiveReviews())
                .setNegativeReviews(dto.sellerNegativeReviews())
                .build();
            productBuilder.setSellerInfo(sellerInfo);
        }
        
        return productBuilder.build();
    }
    
    private Question mapDtoToQuestion(QuestionRowRecord dto) {
        return Question.newBuilder()
            .setId(dto.id())
            .setProductId(dto.productId())
            .setAskerId(dto.askerId())
            .setAskerName(dto.askerName() != null ? dto.askerName() : "")
            .setQuestion(dto.question() != null ? dto.question() : "")
            .setAnswer(dto.answer() != null ? dto.answer() : "")
            .setAnsweredBy(dto.answeredBy() != null ? dto.answeredBy() : 0)
            .setAnswererName(dto.answererName() != null ? dto.answererName() : "")
            .setCreatedAt(dto.createdAtSeconds())
            .setAnsweredAt(dto.answeredAtSeconds())
            .build();
    }
    
    /**
     * What a viewer may see of a bid. Only the bidder sees the maximum they
     * entered; everyone else, the seller included, sees the public price.
     */
    static double visibleAmount(double maxAmount, double publicPrice, int bidderId, int viewerId) {
        return bidderId == viewerId ? maxAmount : Math.min(maxAmount, publicPrice);
    }

    /** The bidder's id for themselves and the seller, who needs it to reject a bidder; 0 for everyone else. */
    static int visibleBidderId(com.auction.entities.database.Product product, int bidderId, int viewerId) {
        return viewerId == bidderId || viewerId == product.getSellerId() ? bidderId : 0;
    }

    private Bid mapDtoToBid(BidRowRecord dto, com.auction.entities.database.Product product, int userId) {
        return Bid.newBuilder()
            .setId(dto.id())
            .setProductId(dto.productId())
            .setBidderId(visibleBidderId(product, dto.bidderId(), userId))
            .setBidderNameMasked(dto.bidderNameMasked())
            .setAmount(visibleAmount(dto.amount(), dto.priceAfter(), dto.bidderId(), userId))
            .setIsAuto(dto.isAuto())
            .setCreatedAt(dto.createdAtSeconds())
            .setIsCurrentUser(dto.bidderId() == userId)
            .build();
    }
    
    private BidHistoryItem mapDtoToBidHistoryItem(BidHistoryRowRecord dto) {
        return BidHistoryItem.newBuilder()
            .setBidId(dto.bidId())
            .setProductId(dto.productId())
            .setProductTitle(dto.productTitle() != null ? dto.productTitle() : "")
            .setProductPrimaryImage(dto.productPrimaryImage() != null ? dto.productPrimaryImage() : "")
            .setBidAmount(dto.bidAmount())
            .setCurrentPrice(dto.currentPrice())
            .setIsAuto(dto.isAuto() != 0)
            .setIsWinning(dto.isWinning() != 0 && dto.isBanned() == 0)
            .setProductStatus(dto.productStatus() != null ? dto.productStatus() : "")
            .setBidCreatedAt(dto.bidCreatedAt().toEpochSecond())
            .setProductEndsAt(dto.productEndsAt().toEpochSecond())
            .build();
    }

    private ProductImage mapToProductImage(ImageRowRecord dto) {
        return ProductImage.newBuilder()
                .setId(dto.id())
                .setProductId(dto.product_id())
                .setUrl(dto.url())
                .setIsPrimary(dto.is_primary())
                .setCreatedAt(dto.created_at().toEpochSecond())
                .build();
    }
    
    // Helper records for return types
    public static record WatchlistResult(List<Product> products, PageInfo pageInfo) {}
    public static record QuestionResult(int questionId, long createdAt) {}
    public static record QuestionsResult(List<Question> questions, PageInfo pageInfo) {}
    public static record BidsResult(List<Bid> bids, PageInfo pageInfo) {}
    public static record MyBidsResult(List<BidHistoryItem> bids, PageInfo pageInfo) {}
    public static record NotificationsResult(List<UserNotification> notifications, long unreadCount) {}
    public static record BidderRatingsResult(
        int positiveReviews,
        int negativeReviews,
        List<BidderReview> reviews,
        int totalCount
    ) {}
    public static record BidderReview(
        int id,
        int fromUserId,
        String fromUserName,
        String comment,
        String createdAt
    ) {}

    /**
     * Get user notifications (all notifications, no pagination)
     * Flow: 
     * 1. Query all notifications from NotificationRepository for the user
     * 2. Get unread count
     * 3. Map Notification entities to UserNotification proto messages
     * 4. Return NotificationsResult with notifications list and unread count
     */
    public Mono<NotificationsResult> getUserNotifications(int userId) {
        log.info("Getting notifications for userId={}", userId);
        
        // Get all notifications ordered by created_at DESC (newest first)
        Mono<List<UserNotification>> notificationsMono = 
            notificationRepository.findByUserIdPaginated(userId, 100, 0) // Get latest 100
                .map(notification -> UserNotification.newBuilder()
                    .setId(notification.getId())
                    .setUserId(notification.getUserId())
                    .setType(notification.getType() != null ? notification.getType() : "")
                    .setPayload(notification.getPayload() != null ? notification.getPayload() : "")
                    .setIsRead(notification.getIsRead() != null ? notification.getIsRead() : false)
                    .setCreatedAt(notification.getCreatedAt() != null ? 
                        notification.getCreatedAt().toEpochSecond(java.time.ZoneOffset.UTC) : 0)
                    .build())
                .collectList();
        
        // Get unread count
        Mono<Long> unreadCountMono = notificationRepository.countUnreadByUserId(userId);
        
        return Mono.zip(notificationsMono, unreadCountMono)
            .map(tuple -> new NotificationsResult(tuple.getT1(), tuple.getT2()))
            .doOnNext(result -> log.info("Retrieved {} notifications, {} unread for userId={}", 
                result.notifications().size(), result.unreadCount(), userId));
    }

    /**
     * Mark notification as read
     * Flow:
     * 1. Verify notification exists and belongs to user
     * 2. Mark notification as read in NotificationRepository
     * 3. Return success message
     */
    public Mono<String> markNotificationAsRead(int notificationId, int userId) {
        log.info("Marking notification as read - notificationId={}, userId={}", notificationId, userId);
        
        return notificationRepository.findByIdAndUserId(notificationId, userId)
            .switchIfEmpty(Mono.error(new IllegalArgumentException("Notification not found or does not belong to user")))
            .flatMap(notification -> {
                if (notification.getIsRead()) {
                    return Mono.just("Notification already marked as read");
                }
                return notificationRepository.markAsRead(notificationId, userId)
                    .map(rowsUpdated -> {
                        if (rowsUpdated > 0) {
                            log.info("Marked notification {} as read for user {}", notificationId, userId);
                            return "Notification marked as read successfully";
                        } else {
                            log.warn("No rows updated when marking notification {} as read", notificationId);
                            return "Notification already marked as read";
                        }
                    });
            });
    }

    /**
     * Get bidder ratings and reviews
     */
    public Mono<BidderRatingsResult> getBidderRatings(int bidderId, int page, int pageSize) {
        int offset = (page - 1) * pageSize;
        
        return Mono.zip(
            // Get total count
            productRepository.findUserById(bidderId),
            // Get paginated reviews
            reviewRepository.findByToUserIdOrderByCreatedAtDesc(bidderId)
                .skip(offset)
                .take(pageSize)
                .flatMap(review -> {
                    // Get username for from_user_id
                    Mono<String> userNameMono = productRepository.getUserFullName(review.getFromUserId())
                        .defaultIfEmpty("User #" + review.getFromUserId());
                    
                    return userNameMono.map(userName -> new BidderReview(
                        review.getId(),
                        review.getFromUserId(),
                        userName,
                        review.getComment() != null ? review.getComment() : "",
                        String.valueOf(TimeUtils.toEpochSecond(review.getCreatedAt()) * 1000)
                    ));
                })
                .collectList()
        ).map(tuple -> {
            User bidder = tuple.getT1();
            List<BidderReview> reviews = tuple.getT2();

            return new BidderRatingsResult(
                    bidder.getPositiveReviews(),
                bidder.getNegativeReviews(),
                reviews,
                    bidder.getPositiveReviews() +  bidder.getNegativeReviews()
            );
        });
    }

    /** The bidders with the highest maximums, best first. */
    public Mono<TopBiddersResult> getTopBidders(int productId, int viewerId, int limit) {
        int actualLimit = Math.min(
            limit > 0 ? limit : ServiceConstants.TOP_BIDDERS_DEFAULT_LIMIT,
            ServiceConstants.TOP_BIDDERS_MAX_LIMIT
        );

        return productRepository.findById(productId)
            .switchIfEmpty(ServiceExceptionUtils.productNotFound(productId))
            .flatMap(product -> proxyBidRepository.findRanking(productId, actualLimit)
                .map(row -> new TopBidderItem(
                    visibleBidderId(product, row.bidderId(), viewerId),
                    maskEmail(row.email()),
                    visibleAmount(row.maxAmount().doubleValue(), product.getCurrentPrice().doubleValue(),
                        row.bidderId(), viewerId),
                    row.placedAt().toEpochSecond(ZoneOffset.ofHours(7))))
                .collectList())
            .map(TopBiddersResult::new)
            .doOnError(e -> log.error("Error getting top bidders for product {}: {}", productId, e.getMessage(), e));
    }
    
    private String maskEmail(String email) {
        if (email == null || !email.contains("@")) {
            return "***";
        }
        int atIndex = email.indexOf('@');
        if (atIndex <= 2) {
            return "*****" + email.substring(atIndex);
        }
        return email.substring(0, 2) + "***" + email.substring(atIndex);
    }
    
    public static record TopBiddersResult(List<TopBidderItem> topBidders) {}
    public static record TopBidderItem(
        int bidderId,
        String bidderNameMasked,
        double bidAmount,
        long bidTime
    ) {}
    
    /**
     * Request role upgrade to seller
     */
    public Mono<RequestRoleUpgradeResult> requestRoleUpgrade(int userId) {
        log.info("User {} requesting role upgrade to seller", userId);

        // Check if user already has a pending request
        return productRepository.countPendingUpgradeRequests(userId)
            .flatMap(count -> {
                if (count > 0) {
                    log.warn("User {} already has a pending upgrade request", userId);
                    return ServiceExceptionUtils.duplicateUpgradeRequest();
                }

                // Create new upgrade request
                return productRepository.insertUpgradeRequest(userId)
                    .then(Mono.defer(() -> {
                        log.info("Upgrade request created successfully for user {}", userId);
                        return Mono.just(new RequestRoleUpgradeResult(
                            true,
                            ServiceConstants.SUCCESS_UPGRADE_REQUEST_SUBMITTED,
                            1
                        ));
                    }));
            })
            .doOnError(e -> log.error("Error creating upgrade request for user {}: {}",
                userId, e.getMessage(), e));
    }
    
    /**
     * Get role upgrade request status for user
     */
    public Mono<GetRoleUpgradeRequestStatusResult> getRoleUpgradeRequestStatus(int userId) {
        log.info("Getting role upgrade request status for user {}", userId);

        return productRepository.getRoleUpgradeRequest(userId)
            .map(request -> {
                log.info("Found upgrade request for user {}: status={}", userId, request.status());
                return new GetRoleUpgradeRequestStatusResult(
                    true,
                    "Request status retrieved successfully",
                    true,
                    request.status(),
                    request.createdAt().toEpochSecond()
                );
            })
            .switchIfEmpty(Mono.defer(() -> {
                log.info("No upgrade request found for user {}", userId);
                return Mono.just(new GetRoleUpgradeRequestStatusResult(
                    true,
                    ServiceConstants.SUCCESS_NO_UPGRADE_REQUEST,
                    false,
                    "not_found",
                    0
                ));
            }))
            .doOnError(e -> log.error("Error getting upgrade request status for user {}: {}",
                userId, e.getMessage(), e));
    }
    
    public static record RequestRoleUpgradeResult(boolean success, String message, int requestId) {}
    public static record GetRoleUpgradeRequestStatusResult(
        boolean success, 
        String message, 
        boolean hasRequest, 
        String status, 
        long createdAt
    ) {}

    /**
     * Get bidder's orders
     * Flow:
     * 1. Query orders from database where buyer_id = userId
     * 2. Apply pagination
     * 3. Filter by order status if provided
     * 4. Return list of orders with product info
     */
    public Mono<BidderOrdersResult> getBidderListOrder(int userId, int page, int limit, String status) {
        log.info("Getting orders for user {} with status={}, page={}, limit={}", userId, status, page, limit);

        // Validate pagination
        int validPage = Math.max(ServiceConstants.MIN_PAGE, page);
        int validLimit = Math.min(Math.max(ServiceConstants.MIN_PAGE_SIZE, limit), ServiceConstants.MAX_PAGE_SIZE);
        int offset = (validPage - 1) * validLimit;
        
        return orderRepository.findOrdersByBuyerId(userId, status, validLimit, offset)
            .collectList()
            .flatMap(orders -> {
                if (orders.isEmpty()) {
                    PageInfo pageInfo = PageInfo.newBuilder()
                            .setCurrentPage(validPage)
                            .setPageSize(validLimit)
                            .setTotalItems(0)
                            .setTotalPages(0)
                            .setHasNext(false)
                            .setHasPrevious(false)
                            .build();
                    log.info("No orders found for user {}", userId);
                    return Mono.just(new BidderOrdersResult(
                        java.util.Collections.emptyList(),
                            pageInfo
                    ));
                }
                
                // Get total count for pagination
                return orderRepository.countOrdersByBuyerId(userId, status)
                    .flatMap(totalCount -> {
                        // Fetch product and seller info for each order
                        List<Mono<OrderItem>> orderItemMonos = orders.stream()
                            .map(order -> {
                                // Fetch product title
                                Mono<String> productTitleMono = productRepository.findById(order.getProductId())
                                    .map(com.auction.entities.database.Product::getTitle)
                                    .defaultIfEmpty("Unknown Product");
                                
                                // Fetch product primary image
                                Mono<String> productImageMono = productRepository.getProductImages(order.getProductId())
                                    .filter(ImageRowRecord::is_primary)
                                    .next()
                                    .map(ImageRowRecord::url)
                                    .defaultIfEmpty("");
                                
                                // Fetch seller name
                                Mono<String> sellerNameMono = productRepository.getUserFullName(order.getSellerId())
                                    .defaultIfEmpty("Seller #" + order.getSellerId());
                                
                                return Mono.zip(productTitleMono, productImageMono, sellerNameMono)
                                    .map(tuple -> {
                                        String productTitle = tuple.getT1();
                                        String productImage = tuple.getT2();
                                        String sellerName = tuple.getT3();
                                        
                                        return OrderItem.newBuilder()
                                            .setId(order.getId())
                                            .setProductId(order.getProductId())
                                            .setProductTitle(productTitle)
                                            .setProductImage(productImage)
                                            .setAmount(order.getAmount().doubleValue())
                                            .setStatus(order.getStatus())
                                            .setSellerId(order.getSellerId())
                                            .setSellerName(sellerName)
                                            .setCreatedAt(order.getCreatedAt().toEpochSecond(ZoneOffset.ofHours(7)))
                                            .setUpdatedAt(order.getUpdatedAt().toEpochSecond(ZoneOffset.ofHours(7)))
                                            .setPaymentStatus(order.getPaymentStatus() != null ? order.getPaymentStatus() : "pending")
                                            .build();
                                    });
                            })
                            .collect(java.util.stream.Collectors.toList());
                        
                        return Flux.fromIterable(orderItemMonos)
                            .flatMap(mono -> mono)
                            .collectList()
                            .map(orderItems -> {
                                int totalPages = (int) Math.ceil((double) totalCount / validLimit);
                                
                                PageInfo pageInfo = PageInfo.newBuilder()
                                    .setCurrentPage(validPage)
                                    .setPageSize(validLimit)
                                    .setTotalItems(totalCount)
                                    .setTotalPages(totalPages)
                                    .setHasNext(validPage < totalPages)
                                    .setHasPrevious(validPage > 1)
                                    .build();
                                
                                log.info("Retrieved {} orders for user {} (total: {})", 
                                    orderItems.size(), userId, totalCount);
                                
                                return new BidderOrdersResult(orderItems, pageInfo);
                            });
                    });
            })
            .doOnError(e -> log.error("Error getting orders for user {}: {}", userId, e.getMessage(), e));
    }

    /**
     * Get banned products for a bidder
     * Flow:
     * 1. Query banned products from database where bidder_id = userId
     * 2. Apply pagination
     * 3. Return list of banned products with product info
     */
    public Mono<BannedProductsResult> getBannedProducts(int userId, int page, int limit) {
        log.info("Getting banned products for user {} with page={}, limit={}", userId, page, limit);

        // Validate pagination
        int validPage = Math.max(ServiceConstants.MIN_PAGE, page);
        int validLimit = Math.min(Math.max(ServiceConstants.MIN_PAGE_SIZE, limit), ServiceConstants.MAX_PAGE_SIZE);
        int offset = (validPage - 1) * validLimit;
        
        return productRepository.getBannedProductsByUserId(userId, validLimit, offset)
            .collectList()
            .flatMap(bannedProducts -> {
                if (bannedProducts.isEmpty()) {
                    PageInfo pageInfo = PageInfo.newBuilder()
                            .setCurrentPage(validPage)
                            .setPageSize(validLimit)
                            .setTotalItems(0)
                            .setTotalPages(0)
                            .setHasNext(false)
                            .setHasPrevious(false)
                            .build();
                    log.info("No banned products found for user {}", userId);
                    return Mono.just(new BannedProductsResult(
                        java.util.Collections.emptyList(),
                        pageInfo
                    ));
                }
                
                // Get total count for pagination
                return productRepository.countBannedProductsByUserId(userId)
                    .map(totalCount -> {
                        List<BannedProduct> bannedProductItems = bannedProducts.stream()
                            .map(banned -> BannedProduct.newBuilder()
                                .setId(banned.id())
                                .setProductId(banned.productId())
                                .setBidderId(banned.bidderId())
                                .setSellerId(banned.sellerId())
                                .setProductTitle(banned.productTitle() != null ? banned.productTitle() : "")
                                .setProductImage(banned.productImage() != null ? banned.productImage() : "")
                                .setSellerName(banned.sellerName() != null ? banned.sellerName() : "")
                                .setReason(banned.reason() != null ? banned.reason() : "")
                                .setBannedAt(banned.bannedAt().toEpochSecond(ZoneOffset.ofHours(7)))
                                .build())
                            .collect(java.util.stream.Collectors.toList());

                        int totalPages = (int) Math.ceil((double) totalCount / validLimit);
                        
                        PageInfo pageInfo = PageInfo.newBuilder()
                            .setCurrentPage(validPage)
                            .setPageSize(validLimit)
                            .setTotalItems(totalCount)
                            .setTotalPages(totalPages)
                            .setHasNext(validPage < totalPages)
                            .setHasPrevious(validPage > 1)
                            .build();
                        
                        log.info("Retrieved {} banned products for user {} (total: {})", 
                            bannedProducts.size(), userId, totalCount);
                        
                        return new BannedProductsResult(bannedProductItems, pageInfo);
                    });
            })
            .doOnError(e -> log.error("Error getting banned products for user {}: {}", userId, e.getMessage(), e));
    }

    /**
     * Get order by ID with authorization check
     * @param orderId the order ID
     * @param userId the user ID (must be buyer or seller of the order)
     * @return the order details
     */
    public Mono<OrderDetail> getOrderById(int orderId, int userId) {
        log.info("Getting order by ID - orderId: {}, userId: {}", orderId, userId);

        return orderRepository.findById(orderId)
            .switchIfEmpty(ServiceExceptionUtils.orderNotFound(orderId))
            .flatMap(order -> {
                // Authorization check: user must be buyer or seller
                if (!order.getBuyerId().equals(userId) && !order.getSellerId().equals(userId)) {
                    log.warn("User {} is not authorized to access order {}", userId, orderId);
                    return ServiceExceptionUtils.unauthorizedAccess();
                }
                
                return Mono.just(OrderDetail.newBuilder()
                    .setId(order.getId())
                    .setProductId(order.getProductId())
                    .setBuyerId(order.getBuyerId())
                    .setSellerId(order.getSellerId())
                    .setAmount(order.getAmount().doubleValue())
                    .setStatus(order.getStatus() != null ? order.getStatus() : "")
                    .setPaymentMethod(order.getPaymentMethod() != null ? order.getPaymentMethod() : "")
                    .setShippingAddress(order.getShippingAddress() != null ? order.getShippingAddress() : "")
                    .setStripePaymentIntentId(order.getStripePaymentIntentId() != null ? order.getStripePaymentIntentId() : "")
                    .setPaymentStatus(order.getPaymentStatus() != null ? order.getPaymentStatus() : "")
                    .setCreatedAt(order.getCreatedAt() != null ? 
                        order.getCreatedAt().toEpochSecond(ZoneOffset.ofHours(7)) : 0)
                    .setUpdatedAt(order.getUpdatedAt() != null ? 
                        order.getUpdatedAt().toEpochSecond(ZoneOffset.ofHours(7)) : 0)
                    .build());
            })
            .doOnError(e -> log.error("Error getting order by ID - orderId: {}, userId: {}, error: {}", 
                orderId, userId, e.getMessage(), e));
    }
    
    /**
     * Update order payment intent information
     * @param orderId the order ID
     * @param userId the user ID (must be buyer of the order)
     * @param stripePaymentIntentId the Stripe payment intent ID
     * @param paymentStatus the payment status
     * @return the updated order details
     */
    @Transactional
    public Mono<OrderDetail> updateOrderPaymentIntent(int orderId, int userId,
                                                       String stripePaymentIntentId, String paymentStatus,
                                                       String shippingAddress) {
        log.info("Updating order payment intent - orderId: {}, userId: {}, paymentIntentId: {}, status: {}, shippingAddress: {}",
            orderId, userId, stripePaymentIntentId, paymentStatus, shippingAddress != null ? "provided" : "not provided");

        return orderRepository.findByIdForUpdate(orderId)
            .switchIfEmpty(ServiceExceptionUtils.orderNotFound(orderId))
            .flatMap(order -> {
                // Authorization check: user must be buyer
                if (!order.getBuyerId().equals(userId)) {
                    log.warn("User {} is not authorized to update payment for order {}", userId, orderId);
                    return ServiceExceptionUtils.unauthorizedOrderUpdate();
                }
                
                // A paid order must not go back to pending
                if (ServiceConstants.PAYMENT_STATUS_COMPLETED.equals(order.getPaymentStatus())) {
                    return ServiceExceptionUtils.customStateError(ServiceConstants.ERROR_ORDER_ALREADY_PAID);
                }
                if (ServiceConstants.ORDER_STATUS_CANCELLED.equals(order.getStatus())) {
                    return ServiceExceptionUtils.customStateError("This order was cancelled");
                }

                Mono<Void> updateMono;
                if (shippingAddress != null && !shippingAddress.trim().isEmpty()) {
                    updateMono = orderRepository.updateOrderPaymentIntentWithShipping(
                        orderId, stripePaymentIntentId, paymentStatus, shippingAddress);
                } else {
                    updateMono = orderRepository.updateOrderPaymentIntent(orderId, stripePaymentIntentId, paymentStatus);
                }
                
                return updateMono
                    .then(orderRepository.findById(orderId))
                    .map(updatedOrder -> OrderDetail.newBuilder()
                        .setId(updatedOrder.getId())
                        .setProductId(updatedOrder.getProductId())
                        .setBuyerId(updatedOrder.getBuyerId())
                        .setSellerId(updatedOrder.getSellerId())
                        .setAmount(updatedOrder.getAmount().doubleValue())
                        .setStatus(updatedOrder.getStatus() != null ? updatedOrder.getStatus() : "")
                        .setPaymentMethod(updatedOrder.getPaymentMethod() != null ? updatedOrder.getPaymentMethod() : "")
                        .setShippingAddress(updatedOrder.getShippingAddress() != null ? updatedOrder.getShippingAddress() : "")
                        .setStripePaymentIntentId(updatedOrder.getStripePaymentIntentId() != null ? updatedOrder.getStripePaymentIntentId() : "")
                        .setPaymentStatus(updatedOrder.getPaymentStatus() != null ? updatedOrder.getPaymentStatus() : "")
                        .setCreatedAt(updatedOrder.getCreatedAt() != null ? 
                            updatedOrder.getCreatedAt().toEpochSecond(ZoneOffset.ofHours(7)) : 0)
                        .setUpdatedAt(updatedOrder.getUpdatedAt() != null ? 
                            updatedOrder.getUpdatedAt().toEpochSecond(ZoneOffset.ofHours(7)) : 0)
                        .build());
            })
            .doOnError(e -> log.error("Error updating order payment intent - orderId: {}, userId: {}, error: {}", 
                orderId, userId, e.getMessage(), e));
    }
    
    @Transactional
    public Mono<OrderDetail> confirmPayment(int orderId, int userId, String paymentIntentId) {
        log.info("Confirming payment - orderId: {}, userId: {}, paymentIntentId: {}", orderId, userId, paymentIntentId);

        return orderRepository.findByIdForUpdate(orderId)
            .switchIfEmpty(ServiceExceptionUtils.orderNotFound(orderId))
            .flatMap(order -> {
                // Authorization check: user must be buyer
                if (!order.getBuyerId().equals(userId)) {
                    log.warn("User {} is not authorized to confirm payment for order {}", userId, orderId);
                    return ServiceExceptionUtils.unauthorizedOrderUpdate();
                }

                // Verify payment intent ID matches
                if (order.getStripePaymentIntentId() == null || !order.getStripePaymentIntentId().equals(paymentIntentId)) {
                    log.warn("Payment intent ID mismatch for order {} - expected: {}, got: {}",
                        orderId, order.getStripePaymentIntentId(), paymentIntentId);
                    return ServiceExceptionUtils.paymentIntentMismatch();
                }
                
                if (ServiceConstants.ORDER_STATUS_CANCELLED.equals(order.getStatus())) {
                    log.error("A cancelled order was paid, refund the buyer - orderId: {}, paymentIntentId: {}",
                        orderId, paymentIntentId);
                }

                return orderRepository.confirmPayment(orderId, paymentIntentId)
                    .then(orderRepository.findById(orderId))
                    .map(updatedOrder -> OrderDetail.newBuilder()
                        .setId(updatedOrder.getId())
                        .setProductId(updatedOrder.getProductId())
                        .setBuyerId(updatedOrder.getBuyerId())
                        .setSellerId(updatedOrder.getSellerId())
                        .setAmount(updatedOrder.getAmount().doubleValue())
                        .setStatus(updatedOrder.getStatus() != null ? updatedOrder.getStatus() : "")
                        .setPaymentMethod(updatedOrder.getPaymentMethod() != null ? updatedOrder.getPaymentMethod() : "")
                        .setShippingAddress(updatedOrder.getShippingAddress() != null ? updatedOrder.getShippingAddress() : "")
                        .setStripePaymentIntentId(updatedOrder.getStripePaymentIntentId() != null ? updatedOrder.getStripePaymentIntentId() : "")
                        .setPaymentStatus(updatedOrder.getPaymentStatus() != null ? updatedOrder.getPaymentStatus() : "")
                        .setCreatedAt(updatedOrder.getCreatedAt() != null ? 
                            updatedOrder.getCreatedAt().toEpochSecond(ZoneOffset.ofHours(7)) : 0)
                        .setUpdatedAt(updatedOrder.getUpdatedAt() != null ? 
                            updatedOrder.getUpdatedAt().toEpochSecond(ZoneOffset.ofHours(7)) : 0)
                        .build());
            })
            .doOnError(e -> log.error("Error confirming payment - orderId: {}, userId: {}, error: {}", 
                orderId, userId, e.getMessage(), e));
    }

    // Helper records for new endpoints
    public record BidderOrdersResult(
        List<OrderItem> orders,
        PageInfo pageInfo
    ) {}
    
    public record BannedProductsResult(
        List<BannedProduct> bannedProducts,
        PageInfo pageInfo
    ) {}
}
