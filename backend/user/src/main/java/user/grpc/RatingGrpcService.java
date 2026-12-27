package user.grpc;

import com.auction.grpc.GrpcErrorHandler;
import com.auction.proto.rating.*;
import org.springframework.grpc.server.service.GrpcService;
import reactor.core.publisher.Mono;
import user.service.RatingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * gRPC implementation of RatingService
 * Handles user rating operations for products and sellers
 */
@GrpcService
public class RatingGrpcService extends ReactorRatingServiceGrpc.RatingServiceImplBase {
    private static final Logger log = LoggerFactory.getLogger(RatingGrpcService.class);
    private final RatingService ratingService;

    public RatingGrpcService(RatingService ratingService) {
        this.ratingService = ratingService;
    }

    @Override
    public Mono<AddUserRatingResponse> addUserRating(Mono<AddUserRatingRequest> request) {
        return request.doOnNext(req -> log.debug("add user rating request"))
                .flatMap(req ->
            ratingService.addUserRating(req)
                .map(result -> result)
                .doOnNext(result -> log.debug("add user rating response"))
                .onErrorResume(e -> {
                    log.error("Add user rating error: {}", e.getMessage());
                    return Mono.just(AddUserRatingResponse.newBuilder()
                        .setSuccess(false)
                        .setMessage("Failed to add rating: " + GrpcErrorHandler.publicMessage(e))
                        .build());
                })
        );
    }

    @Override
    public Mono<DeleteUserRatingResponse> deleteUserRating(Mono<DeleteUserRatingRequest> request) {
        return request.doOnNext(req -> log.debug("delete user rating request"))
                .flatMap(req ->
            ratingService.deleteUserRating(req)
                .map(result -> result)
                .doOnNext(result -> log.debug("delete user rating response"))
                .onErrorResume(e -> {
                    log.error("Delete user rating error: {}", e.getMessage());
                    return Mono.just(DeleteUserRatingResponse.newBuilder()
                        .setSuccess(false)
                        .setMessage("Failed to delete rating: " + GrpcErrorHandler.publicMessage(e))
                        .build());
                })
        );
    }

    @Override
    public Mono<GetUserRatingsResponse> getUserRatings(Mono<GetUserRatingsRequest> request) {
        return request.doOnNext(req -> log.debug("get user ratings request"))
                .flatMap(req ->
            ratingService.getUserRatings(req)
                .map(result -> result)
                .doOnNext(result -> log.debug("get user rating response"))
                .onErrorResume(e -> {
                    log.error("Get user ratings error: {}", e.getMessage());
                    return Mono.just(GetUserRatingsResponse.newBuilder()
                        .setMessage("Failed to fetch ratings: " + GrpcErrorHandler.publicMessage(e))
                        .build());
                })
        );
    }
}
