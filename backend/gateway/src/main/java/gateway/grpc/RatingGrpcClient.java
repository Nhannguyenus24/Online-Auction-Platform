package gateway.grpc;


import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import com.auction.proto.rating.*;

import io.grpc.ManagedChannel;
import reactor.core.publisher.Mono;

@Component
public class RatingGrpcClient {
    private static final Logger log = LoggerFactory.getLogger(RatingGrpcClient.class);
    
    private final ReactorRatingServiceGrpc.ReactorRatingServiceStub ratingServiceStub;

    public RatingGrpcClient(@Qualifier("userChannel") ManagedChannel channel) {
        ratingServiceStub = ReactorRatingServiceGrpc.newReactorStub(channel);
    }

    // Add or update user rating
    public Mono<AddUserRatingResponse> addUserRating(AddUserRatingRequest request) {
        log.debug("gRPC addUserRating request");
        return ratingServiceStub.addUserRating(Mono.just(request));
    }

    // Delete user rating
    public Mono<DeleteUserRatingResponse> deleteUserRating(DeleteUserRatingRequest request) {
        log.debug("gRPC deleteUserRating request");
        return ratingServiceStub.deleteUserRating(Mono.just(request));
    }

    // Get user ratings
    public Mono<GetUserRatingsResponse> getUserRatings(GetUserRatingsRequest request) {
        log.debug("gRPC getUserRatings request");
        return ratingServiceStub.getUserRatings(Mono.just(request));
    }
}
