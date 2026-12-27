package user.service;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.auction.entities.database.Review;
import com.auction.proto.rating.AddUserRatingRequest;

import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import user.repository.ReviewRepository;
import user.repository.UserRepository;

class RatingServiceTest {
    private static final int FROM = 1, TO = 2, PRODUCT = 3;
    private static final AddUserRatingRequest DISLIKE = AddUserRatingRequest.newBuilder()
        .setFromUserId(FROM).setToUserId(TO).setProductId(PRODUCT).setLike(false).build();

    private final ReviewRepository reviews = mock(ReviewRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final RatingService service = new RatingService(reviews, users);

    @BeforeEach
    void setUp() {
        when(users.lockById(TO)).thenReturn(Mono.just(TO));
        when(users.incrementNegativeReviews(TO)).thenReturn(Mono.just(1));
        when(reviews.findByFromUserIdAndToUserIdAndProductId(FROM, TO, PRODUCT)).thenReturn(Mono.empty());
        when(reviews.save(any())).thenReturn(Mono.just(Review.builder().id(5).build()));
    }

    @Test
    void strangersCannotLowerARating() {
        when(users.countOrdersBetween(FROM, TO, PRODUCT)).thenReturn(Mono.just(0L));
        StepVerifier.create(service.addUserRating(DISLIKE)).expectErrorMessage(RatingService.NO_SALE).verify();
        verify(reviews, never()).save(any());
        verify(users, never()).incrementNegativeReviews(anyInt());
    }

    @Test
    void theOtherSideOfASaleCan() {
        when(users.countOrdersBetween(FROM, TO, PRODUCT)).thenReturn(Mono.just(1L));
        assertTrue(service.addUserRating(DISLIKE).block().getSuccess());
        verify(users).incrementNegativeReviews(TO);
    }
}
