package gateway.grpc;


import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import com.auction.proto.admin.product.*;
import com.auction.utils.JsonUtils;
import com.auction.grpc.GrpcConstants;
import com.auction.config.ConfigConstants;

import io.grpc.ManagedChannel;
import reactor.core.publisher.Mono;

/**
 * gRPC client for Admin Product Service.
 *
 * Manages the connection to the remote Admin Product Service and provides
 * reactive stubs for calling remote procedures.
 *
 * Features:
 * - Connection pooling with keep-alive
 * - Proper channel lifecycle management
 * - Error handling and timeout configuration
 * - Graceful shutdown
 *
 */
@Component
public class AdminProductGrpcClient {
    private static final Logger log = LoggerFactory.getLogger(AdminProductGrpcClient.class);

    private final ReactorAdminProductServiceGrpc.ReactorAdminProductServiceStub adminProductServiceStub;

    public AdminProductGrpcClient(@Qualifier("productsChannel") ManagedChannel channel) {
        adminProductServiceStub = ReactorAdminProductServiceGrpc.newReactorStub(channel);
    }

    /**
     * Creates a new product category.
     *
     * @param request The category creation request
     * @return Response containing category ID and status
     */
    public Mono<CreateCategoryResponse> createCategory(CreateCategoryRequest request) {
        log.debug("Creating category: {}", request.getName());
        return adminProductServiceStub.createCategory(Mono.just(request))
            .timeout(java.time.Duration.ofMillis(GrpcConstants.MEDIUM_TIMEOUT_MS))
            .doOnError(e -> log.error("Error creating category: {}", e.getMessage()))
            .onErrorMap(e -> new RuntimeException("Failed to create category: " + e.getMessage(), e));
    }

    /**
     * Updates an existing product category.
     *
     * @param request The category update request
     * @return Response with update status
     */
    public Mono<UpdateCategoryResponse> updateCategory(UpdateCategoryRequest request) {
        log.debug("Updating category: {}", request.getCategoryId());
        return adminProductServiceStub.updateCategory(Mono.just(request))
            .timeout(java.time.Duration.ofMillis(GrpcConstants.MEDIUM_TIMEOUT_MS))
            .doOnError(e -> log.error("Error updating category {}: {}", request.getCategoryId(), e.getMessage()))
            .onErrorMap(e -> new RuntimeException("Failed to update category: " + e.getMessage(), e));
    }

    /**
     * Deletes a product category.
     *
     * @param request The category deletion request
     * @return Response with deletion status
     */
    public Mono<DeleteCategoryResponse> deleteCategory(DeleteCategoryRequest request) {
        log.debug("Deleting category: {}", request.getCategoryId());
        return adminProductServiceStub.deleteCategory(Mono.just(request))
            .timeout(java.time.Duration.ofMillis(GrpcConstants.MEDIUM_TIMEOUT_MS))
            .doOnError(e -> log.error("Error deleting category {}: {}", request.getCategoryId(), e.getMessage()))
            .onErrorMap(e -> new RuntimeException("Failed to delete category: " + e.getMessage(), e));
    }

    /**
     * Removes a product from the catalog.
     *
     * @param request The product removal request with reason
     * @return Response with removal status
     */
    public Mono<RemoveProductResponse> removeProduct(RemoveProductRequest request) {
        log.debug("Removing product: {}, reason: {}", request.getProductId(), request.getReason());
        return adminProductServiceStub.removeProduct(Mono.just(request))
            .timeout(java.time.Duration.ofMillis(GrpcConstants.MEDIUM_TIMEOUT_MS))
            .doOnError(e -> log.error("Error removing product {}: {}", request.getProductId(), e.getMessage()))
            .onErrorMap(e -> new RuntimeException("Failed to remove product: " + e.getMessage(), e));
    }

    /** Bidders who often bid on one seller's auctions and rarely win. */
    public Mono<SuspiciousBiddersResponse> getSuspiciousBidders(SuspiciousBiddersRequest request) {
        return adminProductServiceStub.getSuspiciousBidders(Mono.just(request))
            .timeout(java.time.Duration.ofMillis(GrpcConstants.MEDIUM_TIMEOUT_MS));
    }
}
