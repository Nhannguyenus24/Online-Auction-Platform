package products.grpc;

import java.math.BigDecimal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.grpc.server.service.GrpcService;

import com.auction.grpc.GrpcErrorHandler;
import com.auction.proto.user.*;

import products.service.AuctionMetrics;
import products.service.AuctionService;
import products.service.BidderService;
import reactor.core.publisher.Mono;

/**
 * gRPC implementation of UserService for Bidder operations
 * Gateway will call this service for bidder-related functionality
 */
@GrpcService
public class BidderGrpcService extends ReactorUserServiceGrpc.UserServiceImplBase {
    private static final Logger log = LoggerFactory.getLogger(BidderGrpcService.class);
    private final BidderService bidderService;
    private final AuctionService auctionService;
    private final AuctionMetrics metrics;

    public BidderGrpcService(BidderService bidderService, AuctionService auctionService,
                             AuctionMetrics metrics) {
        this.bidderService = bidderService;
        this.auctionService = auctionService;
        this.metrics = metrics;
    }

    /** Exact for every amount the auction accepts; null for NaN and infinity, which it refuses. */
    private static BigDecimal toMoney(double amount) {
        return Double.isFinite(amount) ? BigDecimal.valueOf(amount) : null;
    }

    @Override
    public Mono<GetProductDetailsResponse> getProductDetails(Mono<GetProductDetailsRequest> request) {
        return request.doOnNext(req -> log.debug("get product details request"))
                .flatMap(req ->
                    bidderService.getProductDetails(req.getProductId(), req.getUserId())
                        .map(product -> GetProductDetailsResponse.newBuilder()
                            .setProduct(product)
                            .setSuccess(true)
                            .setMessage("Product details retrieved successfully")
                            .build())
                        .doOnNext(resp -> log.debug("get product details response"))
                        .onErrorResume(e -> {
                            log.error("Get product details error for productId={}, userId={}: {}", 
                                req.getProductId(), req.getUserId(), e.getMessage(), e);
                            return Mono.just(GetProductDetailsResponse.newBuilder()
                                .setSuccess(false)
                                .setMessage("Failed to get product details: " + GrpcErrorHandler.publicMessage(e))
                                .build());
                        })
                )
                .doOnError(e -> log.error("Unexpected error in getProductDetails gRPC: {}", e.getMessage(), e))
                .onErrorResume(e -> {
                    log.error("Final fallback error handler: {}", e.getMessage(), e);
                    return Mono.just(GetProductDetailsResponse.newBuilder()
                        .setSuccess(false)
                        .setMessage("Internal server error: " + GrpcErrorHandler.publicMessage(e))
                        .build());
                });
    }

    @Override
    public Mono<GetRelatedProductsResponse> getRelatedProducts(Mono<GetRelatedProductsRequest> request) {
        return request.doOnNext(req -> log.debug("get related products request"))
                .flatMap(req ->
                    bidderService.getRelatedProducts(req.getProductId(), req.getLimit())
                        .collectList()
                        .map(products -> GetRelatedProductsResponse.newBuilder()
                            .addAllProducts(products)
                            .setSuccess(true)
                            .setMessage("Related products retrieved successfully")
                            .build())
                        .doOnNext(resp -> log.debug("get related products response"))
                        .onErrorResume(e -> {
                            log.error("Get related products error: {}", e.getMessage());
                            return Mono.just(GetRelatedProductsResponse.newBuilder()
                                .setSuccess(false)
                                .setMessage("Failed to get related products: " + GrpcErrorHandler.publicMessage(e))
                                .build());
                        })
                );
    }

    @Override
    public Mono<AddToWatchlistResponse> addToWatchlist(Mono<AddToWatchlistRequest> request) {
        return request.doOnNext(req -> log.debug("add to watchlist request"))
                .flatMap(req ->
                    bidderService.addToWatchlist(req.getProductId(), req.getUserId())
                        .map(watchlistId -> AddToWatchlistResponse.newBuilder()
                            .setSuccess(true)
                            .setMessage("Product added to watchlist successfully")
                            .setWatchlistId(watchlistId)
                            .build())
                        .doOnNext(resp -> log.debug("add to watchlist response"))
                        .onErrorResume(e -> {
                            log.error("Add to watchlist error: {}", e.getMessage());
                            return Mono.just(AddToWatchlistResponse.newBuilder()
                                .setSuccess(false)
                                .setMessage("Failed to add to watchlist: " + GrpcErrorHandler.publicMessage(e))
                                .build());
                        })
                );
    }

    @Override
    public Mono<RemoveFromWatchlistResponse> removeFromWatchlist(Mono<RemoveFromWatchlistRequest> request) {
        return request.doOnNext(req -> log.debug("remove from watchlist request"))
                .flatMap(req ->
                    bidderService.removeFromWatchlist(req.getProductId(), req.getUserId())
                        .map(message -> RemoveFromWatchlistResponse.newBuilder()
                            .setSuccess(true)
                            .setMessage(message)
                            .build())
                        .doOnNext(resp -> log.debug("remove from watchlist response"))
                        .onErrorResume(e -> {
                            log.error("Remove from watchlist error: {}", e.getMessage());
                            return Mono.just(RemoveFromWatchlistResponse.newBuilder()
                                .setSuccess(false)
                                .setMessage("Failed to remove from watchlist: " + GrpcErrorHandler.publicMessage(e))
                                .build());
                        })
                );
    }

    @Override
    public Mono<GetWatchlistResponse> getWatchlist(Mono<GetWatchlistRequest> request) {
        return request.doOnNext(req -> log.debug("get watchlist request"))
                .flatMap(req ->
                    bidderService.getWatchlist(req.getUserId(), req.getPage(), req.getLimit(), req.getStatus())
                        .map(result -> GetWatchlistResponse.newBuilder()
                            .addAllProducts(result.products())
                            .setPageInfo(result.pageInfo())
                            .setSuccess(true)
                            .setMessage("Watchlist retrieved successfully")
                            .build())
                        .doOnNext(resp -> log.debug("get watchlist response"))
                        .onErrorResume(e -> {
                            log.error("Get watchlist error: {}", e.getMessage());
                            return Mono.just(GetWatchlistResponse.newBuilder()
                                .setSuccess(false)
                                .setMessage("Failed to get watchlist: " + GrpcErrorHandler.publicMessage(e))
                                .build());
                        })
                );
    }

    @Override
    public Mono<AskQuestionResponse> askQuestion(Mono<AskQuestionRequest> request) {
        return request.doOnNext(req -> log.debug("ask question request"))
                .flatMap(req ->
                    bidderService.askQuestion(req.getProductId(), req.getUserId(), req.getQuestion())
                        .map(result -> AskQuestionResponse.newBuilder()
                            .setSuccess(true)
                            .setMessage("Question submitted successfully")
                            .setQuestionId(result.questionId())
                            .setCreatedAt(result.createdAt())
                            .build())
                        .doOnNext(resp -> log.debug("ask question response"))
                        .onErrorResume(e -> {
                            log.error("Ask question error: {}", e.getMessage());
                            return Mono.just(AskQuestionResponse.newBuilder()
                                .setSuccess(false)
                                .setMessage("Failed to submit question: " + GrpcErrorHandler.publicMessage(e))
                                .build());
                        })
                );
    }

    @Override
    public Mono<GetProductQuestionsResponse> getProductQuestions(Mono<GetProductQuestionsRequest> request) {
        return request.doOnNext(req -> log.debug("get product questions request"))
                .flatMap(req ->
                    bidderService.getProductQuestions(req.getProductId(), req.getPage(), req.getLimit())
                        .map(result -> GetProductQuestionsResponse.newBuilder()
                            .addAllQuestions(result.questions())
                            .setPageInfo(result.pageInfo())
                            .setSuccess(true)
                            .setMessage("Product questions retrieved successfully")
                            .build())
                        .doOnNext(resp -> log.debug("get product questions response"))
                        .onErrorResume(e -> {
                            log.error("Get product questions error: {}", e.getMessage());
                            return Mono.just(GetProductQuestionsResponse.newBuilder()
                                .setSuccess(false)
                                .setMessage("Failed to get product questions: " + GrpcErrorHandler.publicMessage(e))
                                .build());
                        })
                );
    }

    @Override
    public Mono<GetProductBidsResponse> getProductBids(Mono<GetProductBidsRequest> request) {
        return request.doOnNext(req -> log.debug("get product bids request"))
                .flatMap(req ->
                    bidderService.getProductBids(req.getProductId(), req.getUserId(), req.getPage(), req.getLimit())
                        .map(result -> GetProductBidsResponse.newBuilder()
                            .addAllBids(result.bids())
                            .setPageInfo(result.pageInfo())
                            .setSuccess(true)
                            .setMessage("Product bids retrieved successfully")
                            .build())
                        .doOnNext(resp -> log.debug("get product bids response"))
                        .onErrorResume(e -> {
                            log.error("Get product bids error: {}", e.getMessage());
                            return Mono.just(GetProductBidsResponse.newBuilder()
                                .setSuccess(false)
                                .setMessage("Failed to get product bids: " + GrpcErrorHandler.publicMessage(e))
                                .build());
                        })
                );
    }

    @Override
    public Mono<PlaceBidResponse> placeBid(Mono<PlaceBidRequest> request) {
        return request.doOnNext(req -> log.debug("place bid request"))
                .flatMap(req ->
                    metrics.timeBid(auctionService.placeBid(new AuctionService.BidRequest(req.getProductId(), req.getUserId(),
                            toMoney(req.getBidAmount()), req.getIdempotencyKey(), req.getConfirmed())))
                        .map(result -> PlaceBidResponse.newBuilder()
                            .setSuccess(true)
                            .setMessage("Bid placed successfully")
                            .setBidId(result.bidId())
                            .setCurrentPrice(result.currentPrice().doubleValue())
                            .setNextMinBid(result.nextMinBid().doubleValue())
                            .setCreatedAt(result.createdAt())
                            .setIsHighestBidder(result.isHighestBidder())
                            .build())
                        .doOnNext(resp -> log.debug("place bid response"))
                        .onErrorResume(e -> {
                            log.error("Place bid error: {}", e.getMessage());
                            return Mono.just(PlaceBidResponse.newBuilder()
                                .setSuccess(false)
                                .setMessage("Failed to place bid: " + GrpcErrorHandler.publicMessage(e))
                                .setConfirmationRequired(e instanceof AuctionService.ConfirmationRequiredException)
                                .build());
                        })
                );
    }

    @Override
    public Mono<GetMyBidsResponse> getMyBids(Mono<GetMyBidsRequest> request) {
        return request.doOnNext(req -> log.debug("get my bids request"))
                .flatMap(req ->
                    bidderService.getMyBids(req.getUserId(), req.getPage(), req.getLimit(), req.getFilter())
                        .map(result -> GetMyBidsResponse.newBuilder()
                            .addAllBids(result.bids())
                            .setPageInfo(result.pageInfo())
                            .setSuccess(true)
                            .setMessage("Bid history retrieved successfully")
                            .build())
                        .doOnNext(resp -> log.debug("get my bids response"))
                        .onErrorResume(e -> {
                            log.error("Get my bids error: {}", e.getMessage());
                            return Mono.just(GetMyBidsResponse.newBuilder()
                                .setSuccess(false)
                                .setMessage("Failed to get bid history: " + GrpcErrorHandler.publicMessage(e))
                                .build());
                        })
                );
    }

    @Override
    public Mono<GetUserNotificationsResponse> getUserNotifications(Mono<GetUserNotificationsRequest> request) {
        return request.doOnNext(req -> log.debug("get user notifications request"))
                .flatMap(req ->
                    bidderService.getUserNotifications(req.getUserId())
                        .map(result -> GetUserNotificationsResponse.newBuilder()
                            .addAllNotifications(result.notifications())
                            .setUnreadCount(result.unreadCount())
                            .setSuccess(true)
                            .setMessage("Notifications retrieved successfully")
                            .build())
                        .doOnNext(resp -> log.debug("get user notifications response"))
                        .onErrorResume(e -> {
                            log.error("Get user notifications error: {}", e.getMessage());
                            return Mono.just(GetUserNotificationsResponse.newBuilder()
                                .setSuccess(false)
                                .setMessage("Failed to get notifications: " + GrpcErrorHandler.publicMessage(e))
                                .build());
                        })
                );
    }

    @Override
    public Mono<MarkNotificationAsReadResponse> markNotificationAsRead(Mono<MarkNotificationAsReadRequest> request) {
        return request.doOnNext(req -> log.debug("mark notification as read request"))
                .flatMap(req ->
                    bidderService.markNotificationAsRead(req.getNotificationId(), req.getUserId())
                        .map(message -> MarkNotificationAsReadResponse.newBuilder()
                            .setSuccess(true)
                            .setMessage(message)
                            .build())
                        .doOnNext(resp -> log.debug("mark notification as read response"))
                        .onErrorResume(e -> {
                            log.error("Mark notification as read error: {}", e.getMessage());
                            return Mono.just(MarkNotificationAsReadResponse.newBuilder()
                                .setSuccess(false)
                                .setMessage("Failed to mark notification as read: " + GrpcErrorHandler.publicMessage(e))
                                .build());
                        })
                );
    }

    @Override
    public Mono<GetBidderRatingsResponse> getBidderRatings(Mono<GetBidderRatingsRequest> request) {
        return request.doOnNext(req -> log.debug("Get bidder ratings request"))
            .flatMap(req ->
                bidderService.getBidderRatings(req.getBidderId(), req.getPage(), req.getPageSize())
                    .map(result -> {
                        GetBidderRatingsResponse.Builder responseBuilder = GetBidderRatingsResponse.newBuilder()
                            .setPositiveReviews(result.positiveReviews())
                            .setNegativeReviews(result.negativeReviews())
                            .setTotalCount(result.totalCount());
                        
                        // Map reviews
                        result.reviews().forEach(review -> {
                            BidderReview grpcReview = BidderReview.newBuilder()
                                .setId(review.id())
                                .setFromUserId(review.fromUserId())
                                .setFromUserName(review.fromUserName())
                                .setComment(review.comment())
                                .setCreatedAt(review.createdAt())
                                .build();
                            responseBuilder.addReviews(grpcReview);
                        });
                        
                        return responseBuilder.build();
                    })
            )
            .doOnNext(resp -> log.debug("Get bidder ratings response"))
            .onErrorResume(e -> {
                log.error("Get bidder ratings error: {}", e.getMessage(), e);
                return Mono.just(GetBidderRatingsResponse.newBuilder().build());
            });
    }
    
    @Override
    public Mono<BuyNowProductResponse> buyNowProduct(Mono<BuyNowProductRequest> request) {
        return request.doOnNext(req -> log.debug("Buy now product request"))
            .flatMap(req ->
                auctionService.buyNow(req.getProductId(), req.getUserId())
                    .map(result -> BuyNowProductResponse.newBuilder()
                        .setSuccess(true)
                        .setMessage("Product purchased successfully via Buy Now")
                        .setOrderId(result.orderId())
                        .setPrice(result.price().doubleValue())
                        .setCreatedAt(result.createdAt())
                        .build())
                    .doOnNext(resp -> log.debug("Buy now product response"))
                    .onErrorResume(e -> {
                        log.error("Buy now product error: {}", e.getMessage(), e);
                        return Mono.just(BuyNowProductResponse.newBuilder()
                            .setSuccess(false)
                            .setMessage("Failed to buy now: " + GrpcErrorHandler.publicMessage(e))
                            .build());
                    })
            );
    }
    
    @Override
    public Mono<GetTopBiddersResponse> getTopBidders(Mono<GetTopBiddersRequest> request) {
        return request.doOnNext(req -> log.debug("get top bidders request"))
                .flatMap(req ->
                    bidderService.getTopBidders(req.getProductId(), req.getUserId(), req.getLimit())
                        .map(result -> {
                            var responseBuilder = GetTopBiddersResponse.newBuilder()
                                .setSuccess(true)
                                .setMessage("Top bidders retrieved successfully");
                            
                            for (var bidder : result.topBidders()) {
                                responseBuilder.addTopBidders(
                                    TopBidder.newBuilder()
                                        .setBidderId(bidder.bidderId())
                                        .setBidderNameMasked(bidder.bidderNameMasked())
                                        .setBidAmount(bidder.bidAmount())
                                        .setBidTime(bidder.bidTime())
                                        .build()
                                );
                            }
                            
                            return responseBuilder.build();
                        })
                        .doOnNext(resp -> log.debug("get top bidders response"))
                        .onErrorResume(e -> {
                            log.error("Error getting top bidders: {}", e.getMessage(), e);
                            return Mono.just(GetTopBiddersResponse.newBuilder()
                                .setSuccess(false)
                                .setMessage("Error: " + GrpcErrorHandler.publicMessage(e))
                                .build());
                        })
                );
    }
    
    @Override
    public Mono<RequestRoleUpgradeResponse> requestRoleUpgrade(Mono<RequestRoleUpgradeRequest> request) {
        return request.doOnNext(req -> log.debug("request role upgrade request"))
                .flatMap(req ->
                    bidderService.requestRoleUpgrade(req.getUserId())
                        .map(result -> RequestRoleUpgradeResponse.newBuilder()
                            .setSuccess(result.success())
                            .setMessage(result.message())
                            .setRequestId(result.requestId())
                            .build())
                        .doOnNext(resp -> log.debug("request role upgrade response"))
                        .onErrorResume(e -> {
                            log.error("Error requesting role upgrade: {}", e.getMessage(), e);
                            return Mono.just(RequestRoleUpgradeResponse.newBuilder()
                                .setSuccess(false)
                                .setMessage("Error: " + GrpcErrorHandler.publicMessage(e))
                                .setRequestId(0)
                                .build());
                        })
                );
    }
    
    @Override
    public Mono<GetRoleUpgradeRequestStatusResponse> getRoleUpgradeRequestStatus(Mono<GetRoleUpgradeRequestStatusRequest> request) {
        return request.doOnNext(req -> log.debug("get role upgrade request status request"))
                .flatMap(req ->
                    bidderService.getRoleUpgradeRequestStatus(req.getUserId())
                        .map(result -> GetRoleUpgradeRequestStatusResponse.newBuilder()
                            .setSuccess(result.success())
                            .setMessage(result.message())
                            .setHasRequest(result.hasRequest())
                            .setStatus(result.status())
                            .setCreatedAt(result.createdAt())
                            .build())
                        .doOnNext(resp -> log.debug("get role upgrade request status response"))
                        .onErrorResume(e -> {
                            log.error("Error getting role upgrade request status: {}", e.getMessage(), e);
                            return Mono.just(GetRoleUpgradeRequestStatusResponse.newBuilder()
                                .setSuccess(false)
                                .setMessage("Error: " + GrpcErrorHandler.publicMessage(e))
                                .setHasRequest(false)
                                .setStatus("error")
                                .build());
                        })
                );
    }
    
    @Override
    public Mono<GetBidderListOrderResponse> getBidderListOrder(Mono<GetBidderListOrderRequest> request) {
        return request.doOnNext(req -> log.debug("get bidder list order request"))
                .flatMap(req ->
                    bidderService.getBidderListOrder(req.getUserId(), req.getPage(), req.getLimit(), req.getStatus())
                        .map(result -> GetBidderListOrderResponse.newBuilder()
                            .addAllOrders(result.orders())
                            .setPageInfo(result.pageInfo())
                            .setSuccess(true)
                            .setMessage("Orders retrieved successfully")
                            .build())
                        .doOnNext(resp -> log.debug("get bidder list order response"))
                        .onErrorResume(e -> {
                            log.error("Error getting bidder list order: {}", e.getMessage(), e);
                            return Mono.just(GetBidderListOrderResponse.newBuilder()
                                .setSuccess(false)
                                .setMessage("Error: " + GrpcErrorHandler.publicMessage(e))
                                .build());
                        })
                );
    }
    
    @Override
    public Mono<GetBannedProductsResponse> getBannedProducts(Mono<GetBannedProductsRequest> request) {
        return request.doOnNext(req -> log.debug("get banned products request"))
                .flatMap(req ->
                    bidderService.getBannedProducts(req.getUserId(), req.getPage(), req.getLimit())
                        .map(result -> GetBannedProductsResponse.newBuilder()
                            .addAllBannedProducts(result.bannedProducts())
                            .setPageInfo(result.pageInfo())
                            .setSuccess(true)
                            .setMessage("Banned products retrieved successfully")
                            .build())
                        .doOnNext(resp -> log.debug("get banned products response"))
                        .onErrorResume(e -> {
                            log.error("Error getting banned products: {}", e.getMessage(), e);
                            return Mono.just(GetBannedProductsResponse.newBuilder()
                                .setSuccess(false)
                                .setMessage("Error: " + GrpcErrorHandler.publicMessage(e))
                                .build());
                        })
                );
    }
    
    @Override
    public Mono<GetOrderByIdResponse> getOrderById(Mono<GetOrderByIdRequest> request) {
        return request.doOnNext(req -> log.debug("get order by ID request"))
                .flatMap(req ->
                    bidderService.getOrderById(req.getOrderId(), req.getUserId())
                        .map(order -> GetOrderByIdResponse.newBuilder()
                            .setSuccess(true)
                            .setMessage("Order retrieved successfully")
                            .setOrder(order)
                            .build())
                        .doOnNext(resp -> log.debug("get order by ID response"))
                        .onErrorResume(e -> {
                            log.error("Error getting order by ID: {}", e.getMessage(), e);
                            return Mono.just(GetOrderByIdResponse.newBuilder()
                                .setSuccess(false)
                                .setMessage("Error: " + GrpcErrorHandler.publicMessage(e))
                                .build());
                        })
                );
    }
    
    @Override
    public Mono<UpdateOrderPaymentIntentResponse> updateOrderPaymentIntent(Mono<UpdateOrderPaymentIntentRequest> request) {
        return request.doOnNext(req -> log.debug("update order payment intent request"))
                .flatMap(req ->
                    bidderService.updateOrderPaymentIntent(
                        req.getOrderId(), 
                        req.getUserId(),
                        req.getStripePaymentIntentId(),
                        req.getPaymentStatus(),
                        req.getShippingAddress()
                    )
                        .map(order -> UpdateOrderPaymentIntentResponse.newBuilder()
                            .setSuccess(true)
                            .setMessage("Order payment intent updated successfully")
                            .setOrder(order)
                            .build())
                        .doOnNext(resp -> log.debug("update order payment intent response"))
                        .onErrorResume(e -> {
                            log.error("Error updating order payment intent: {}", e.getMessage(), e);
                            return Mono.just(UpdateOrderPaymentIntentResponse.newBuilder()
                                .setSuccess(false)
                                .setMessage("Error: " + GrpcErrorHandler.publicMessage(e))
                                .build());
                        })
                );
    }
    
    @Override
    public Mono<ConfirmPaymentResponse> confirmPayment(Mono<ConfirmPaymentRequest> request) {
        return request.doOnNext(req -> log.debug("confirm payment request"))
                .flatMap(req ->
                    bidderService.confirmPayment(
                        req.getOrderId(),
                        req.getUserId(),
                        req.getPaymentIntentId()
                    )
                        .map(order -> ConfirmPaymentResponse.newBuilder()
                            .setSuccess(true)
                            .setMessage("Payment confirmed successfully")
                            .setOrder(order)
                            .build())
                        .doOnNext(resp -> log.debug("confirm payment response"))
                        .onErrorResume(e -> {
                            log.error("Error confirming payment: {}", e.getMessage(), e);
                            return Mono.just(ConfirmPaymentResponse.newBuilder()
                                .setSuccess(false)
                                .setMessage("Error: " + GrpcErrorHandler.publicMessage(e))
                                .build());
                        })
                );
    }
}

