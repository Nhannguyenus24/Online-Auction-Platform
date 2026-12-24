package gateway.grpc;


import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import com.auctionplatform.seller.grpc.*;

import io.grpc.ManagedChannel;
import reactor.core.publisher.Mono;

@Component
public class SellerGrpcClient {
    private static final Logger log = LoggerFactory.getLogger(SellerGrpcClient.class);
    
    private final ReactorSellerServiceGrpc.ReactorSellerServiceStub sellerServiceStub;

    public SellerGrpcClient(@Qualifier("productsChannel") ManagedChannel channel) {
        sellerServiceStub = ReactorSellerServiceGrpc.newReactorStub(channel);
    }

    // Dashboard / Profile endpoints
    
    // Get Seller Profile
    public Mono<SellerProfileResponse> getSellerProfile(GetSellerProfileRequest request) {
        log.debug("gRPC getSellerProfile request");
        return sellerServiceStub.getSellerProfile(Mono.just(request));
    }

    // Get Active Listings
    public Mono<ProductListResponse> getActiveListings(GetActiveListingsRequest request) {
        log.debug("gRPC getActiveListings request");
        return sellerServiceStub.getActiveListings(Mono.just(request));
    }

    // Get Winner Items
    public Mono<ProductListResponse> getWinnerItems(GetWinnerItemsRequest request) {
        log.debug("gRPC getWinnerItems request");
        return sellerServiceStub.getWinnerItems(Mono.just(request));
    }

    // Get Transaction History
    public Mono<TransactionHistoryResponse> getTransactionHistory(GetTransactionHistoryRequest request) {
        log.debug("gRPC getTransactionHistory request");
        return sellerServiceStub.getTransactionHistory(Mono.just(request));
    }

    // Get Seller Ratings
    public Mono<RatingsResponse> getSellerRatings(GetSellerRatingsRequest request) {
        log.debug("gRPC getSellerRatings request");
        return sellerServiceStub.getSellerRatings(Mono.just(request));
    }

    // Create Auction Listing
    
    public Mono<CreateAuctionListingResponse> createAuctionListing(CreateAuctionListingRequest request) {
        log.debug("gRPC createAuctionListing request");
        return sellerServiceStub.createAuctionListing(Mono.just(request));
    }

    // Product Detail (owner view)
    
    // Get Product Details
    public Mono<ProductDetailsResponse> getProductDetails(GetProductDetailsRequest request) {
        log.debug("gRPC getProductDetails request");
        return sellerServiceStub.getProductDetails(Mono.just(request));
    }

    // Answer Question
    public Mono<AnswerQuestionResponse> answerQuestion(AnswerQuestionRequest request) {
        log.debug("gRPC answerQuestion request");
        return sellerServiceStub.answerQuestion(Mono.just(request));
    }

    // Reject Bidder
    public Mono<RejectBidderResponse> rejectBidder(RejectBidderRequest request) {
        log.debug("gRPC rejectBidder request");
        return sellerServiceStub.rejectBidder(Mono.just(request));
    }

    // Append Product Description
    public Mono<AppendProductDescriptionResponse> appendProductDescription(AppendProductDescriptionRequest request) {
        log.debug("gRPC appendProductDescription request");
        return sellerServiceStub.appendProductDescription(Mono.just(request));
    }

    // Rate Bidder
    public Mono<RateBidderResponse> rateBidder(RateBidderRequest request) {
        log.debug("gRPC rateBidder request");
        return sellerServiceStub.rateBidder(Mono.just(request));
    }

    // Listings Management
    
    // Get Listings
    public Mono<ListingsResponse> getListings(GetListingsRequest request) {
        log.debug("gRPC getListings request");
        return sellerServiceStub.getListings(Mono.just(request));
    }

    // Order Management
    
    // Get Orders
    public Mono<OrdersResponse> getOrders(GetOrdersRequest request) {
        log.debug("gRPC getOrders request");
        return sellerServiceStub.getOrders(Mono.just(request));
    }

    // Confirm Payment Receipt
    public Mono<ConfirmPaymentReceiptResponse> confirmPaymentReceipt(ConfirmPaymentReceiptRequest request) {
        log.debug("gRPC confirmPaymentReceipt request");
        return sellerServiceStub.confirmPaymentReceipt(Mono.just(request));
    }
    
    public Mono<UpdateOrderStatusResponse> updateOrderStatus(UpdateOrderStatusRequest request) {
        log.debug("gRPC updateOrderStatus request");
        return sellerServiceStub.updateOrderStatus(Mono.just(request));
    }
}
