package com.auction.entities.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class LoginRequest {
    private String email;
    private String password;

    /** Only for accounts with two-step login, after a first try answered mfaRequired. */
    private String mfaCode;

    private String recaptchaToken;
}
