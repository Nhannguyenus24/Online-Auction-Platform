package com.auction.entities.dto;

import java.math.BigDecimal;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Request to place a bid on a product")
public record PlaceBidRequest(
    @Schema(description = "The most the bidder is willing to pay, in VND", example = "1500000")
    BigDecimal bidAmount,

    @Schema(description = "Set after the user confirmed an unusually high amount (HTTP 409)", example = "false")
    Boolean confirmed
) {}
