package gateway.grpc;

import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.auction.proto.user.*;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import reactor.core.publisher.Mono;

@Component
public class BidderGrpcClient {
    private static final Logger log = LoggerFactory.getLogger(BidderGrpcClient.class);
    
    @Value("${grpc.product-service.host:localhost}")
    private String productServiceHost;

    @Value("${grpc.product-service.port:9091}")
    private int productServicePort;

    private ManagedChannel channel;
    private ReactorUserServiceGrpc.ReactorUserServiceStub userServiceStub;

    @PostConstruct
    public void init() {
        channel = ManagedChannelBuilder
                .forAddress(productServiceHost, productServicePort)
                .usePlaintext()
                .keepAliveTime(10, TimeUnit.SECONDS)
                .keepAliveTimeout(10, TimeUnit.SECONDS)
                .build();
        
        userServiceStub = ReactorUserServiceGrpc.newReactorStub(channel);
        
        log.info("gRPC User Product Service client initialized: {}:{}", productServiceHost, productServicePort);
    }

    @PreDestroy
    public void shutdown() {
        if (channel != null && !channel.isShutdown()) {
            channel.shutdown();
            log.info("gRPC User Product Service channel shutdown");
        }
    }

    // Get Product Details
    public Mono<GetProductDetailsResponse> getProductDetails(GetProductDetailsRequest request) {
        log.debug("gRPC getProductDetails request");
        return userServiceStub.getProductDetails(Mono.just(request));
    }

    // Get Related Products
    public Mono<GetRelatedProductsResponse> getRelatedProducts(GetRelatedProductsRequest request) {
        log.debug("gRPC getRelatedProducts request");
        return userServiceStub.getRelatedProducts(Mono.just(request));
    }

    // Add to Watchlist
    public Mono<AddToWatchlistResponse> addToWatchlist(AddToWatchlistRequest request) {
        log.debug("gRPC addToWatchlist request");
        return userServiceStub.addToWatchlist(Mono.just(request));
    }

    // Remove from Watchlist
    public Mono<RemoveFromWatchlistResponse> removeFromWatchlist(RemoveFromWatchlistRequest request) {
        log.debug("gRPC removeFromWatchlist request");
        return userServiceStub.removeFromWatchlist(Mono.just(request));
    }

    // Get Watchlist
    public Mono<GetWatchlistResponse> getWatchlist(GetWatchlistRequest request) {
        log.debug("gRPC getWatchlist request");
        return userServiceStub.getWatchlist(Mono.just(request));
    }

    // Ask Question
    public Mono<AskQuestionResponse> askQuestion(AskQuestionRequest request) {
        log.debug("gRPC askQuestion request");
        return userServiceStub.askQuestion(Mono.just(request));
    }

    // Get Product Bids
    public Mono<GetProductBidsResponse> getProductBids(GetProductBidsRequest request) {
        log.debug("gRPC getProductBids request");
        return userServiceStub.getProductBids(Mono.just(request));
    }

    // Place Bid
    public Mono<PlaceBidResponse> placeBid(PlaceBidRequest request) {
        log.debug("gRPC placeBid request");
        return userServiceStub.placeBid(Mono.just(request));
    }

    // Get My Bids
    public Mono<GetMyBidsResponse> getMyBids(GetMyBidsRequest request) {
        log.debug("gRPC getMyBids request");
        return userServiceStub.getMyBids(Mono.just(request));
    }

    // Get Product Questions
    public Mono<GetProductQuestionsResponse> getProductQuestions(GetProductQuestionsRequest request) {
        log.debug("gRPC getProductQuestions request");
        return userServiceStub.getProductQuestions(Mono.just(request));
    }

    // Get User Notifications
    public Mono<GetUserNotificationsResponse> getUserNotifications(GetUserNotificationsRequest request) {
        log.debug("gRPC getUserNotifications request");
        return userServiceStub.getUserNotifications(Mono.just(request));
    }

    // Mark Notification As Read
    public Mono<MarkNotificationAsReadResponse> markNotificationAsRead(MarkNotificationAsReadRequest request) {
        log.debug("gRPC markNotificationAsRead request");
        return userServiceStub.markNotificationAsRead(Mono.just(request));
    }

    // Get Bidder Ratings
    public Mono<GetBidderRatingsResponse> getBidderRatings(GetBidderRatingsRequest request) {
        log.debug("gRPC getBidderRatings request");
        return userServiceStub.getBidderRatings(Mono.just(request));
    }
    
    // Buy Now Product
    public Mono<BuyNowProductResponse> buyNowProduct(BuyNowProductRequest request) {
        log.debug("gRPC buyNowProduct request");
        return userServiceStub.buyNowProduct(Mono.just(request));
    }
    
    // Get Top Bidders
    public Mono<GetTopBiddersResponse> getTopBidders(GetTopBiddersRequest request) {
        log.debug("gRPC getTopBidders request");
        return userServiceStub.getTopBidders(Mono.just(request));
    }
    
    // Request Role Upgrade
    public Mono<RequestRoleUpgradeResponse> requestRoleUpgrade(RequestRoleUpgradeRequest request) {
        log.debug("gRPC requestRoleUpgrade request");
        return userServiceStub.requestRoleUpgrade(Mono.just(request));
    }
    
    // Get Role Upgrade Request Status
    public Mono<GetRoleUpgradeRequestStatusResponse> getRoleUpgradeRequestStatus(GetRoleUpgradeRequestStatusRequest request) {
        log.debug("gRPC getRoleUpgradeRequestStatus request");
        return userServiceStub.getRoleUpgradeRequestStatus(Mono.just(request));
    }
    
    // Get Bidder List Order
    public Mono<GetBidderListOrderResponse> getBidderListOrder(GetBidderListOrderRequest request) {
        log.debug("gRPC getBidderListOrder request");
        return userServiceStub.getBidderListOrder(Mono.just(request));
    }
    
    // Get Banned Products
    public Mono<GetBannedProductsResponse> getBannedProducts(GetBannedProductsRequest request) {
        log.debug("gRPC getBannedProducts request");
        return userServiceStub.getBannedProducts(Mono.just(request));
    }
    
    // Get Order By ID
    public Mono<GetOrderByIdResponse> getOrderById(GetOrderByIdRequest request) {
        log.debug("gRPC getOrderById request");
        return userServiceStub.getOrderById(Mono.just(request));
    }
    
    // Update Order Payment Intent
    public Mono<UpdateOrderPaymentIntentResponse> updateOrderPaymentIntent(UpdateOrderPaymentIntentRequest request) {
        log.debug("gRPC updateOrderPaymentIntent request");
        return userServiceStub.updateOrderPaymentIntent(Mono.just(request));
    }
    
    // Confirm Payment
    public Mono<ConfirmPaymentResponse> confirmPayment(ConfirmPaymentRequest request) {
        log.debug("gRPC confirmPayment request");
        return userServiceStub.confirmPayment(Mono.just(request));
    }
}
