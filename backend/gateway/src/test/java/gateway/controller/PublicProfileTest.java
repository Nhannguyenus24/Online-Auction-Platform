package gateway.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Set;

import org.junit.jupiter.api.Test;

import com.auction.proto.auth.GetProfileResponse;

class PublicProfileTest {

    @Test
    void publicProfileHasNoContactDetails() {
        var profile = AuthController.buildPublicProfileMap(GetProfileResponse.newBuilder()
            .setUserId("1").setEmail("a@b.co").setPhoneNumber("0900").setAddress("1 Main St").build());

        assertEquals(Set.of("userId", "fullName", "role", "createdAt", "positiveReviews", "negativeReviews"),
            profile.keySet());
    }
}
