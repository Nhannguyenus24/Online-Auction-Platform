package gateway.grpc;


import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import com.auction.proto.guest.*;

import io.grpc.ManagedChannel;
import reactor.core.publisher.Mono;

@Component
public class GuestGrpcClient {
    private static final Logger log = LoggerFactory.getLogger(GuestGrpcClient.class);
    
    private final ReactorGuestServiceGrpc.ReactorGuestServiceStub guestServiceStub;

    public GuestGrpcClient(@Qualifier("productsChannel") ManagedChannel channel) {
        guestServiceStub = ReactorGuestServiceGrpc.newReactorStub(channel);
    }

    // Get Categories
    public Mono<GetCategoriesResponse> getCategories(GetCategoriesRequest request) {
        log.debug("gRPC getCategories request");
        return guestServiceStub.getCategories(Mono.just(request));
    }

    // Get Top Ending Products
    public Mono<GetTopProductsResponse> getTopEndingProducts(GetTopEndingProductsRequest request) {
        log.debug("gRPC getTopEndingProducts request");
        return guestServiceStub.getTopEndingProducts(Mono.just(request));
    }

    // Get Top Bid Count Products
    public Mono<GetTopProductsResponse> getTopBidCountProducts(GetTopBidCountProductsRequest request) {
        log.debug("gRPC getTopBidCountProducts request");
        return guestServiceStub.getTopBidCountProducts(Mono.just(request));
    }

    // Get Top Price Products
    public Mono<GetTopProductsResponse> getTopPriceProducts(GetTopPriceProductsRequest request) {
        log.debug("gRPC getTopPriceProducts request");
        return guestServiceStub.getTopPriceProducts(Mono.just(request));
    }

    // List Products by Category
    public Mono<ListProductsByCategoryResponse> listProductsByCategory(ListProductsByCategoryRequest request) {
        log.debug("gRPC listProductsByCategory request");
        return guestServiceStub.listProductsByCategory(Mono.just(request));
    }

    // List Products by Name
    public Mono<ListProductsByCategoryResponse> listProductsByName(ListProductsByNameRequest request) {
        log.debug("gRPC listProductsByName request");
        return guestServiceStub.listProductsByName(Mono.just(request));
    }
}
