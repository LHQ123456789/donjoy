package dev.donjoy.dto;

import lombok.Data;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class BookingViews {
    private BookingViews() {}

    @Data
    public static class Submit {
        private String requestId;
        private List<Long> slotIds;
    }

    @Data
    public static class RefundRequest {
        private String requestId;
        private List<Long> reservationIds;
    }

    @Data
    public static class Order {
        private Long id;
        private Long userId;
        private String requestId;
        private Long venueId;
        private String venueName;
        private LocalDate playDate;
        private int totalCents;
        private int refundedCents;
        private String status;
        private LocalDateTime createdAt;
        private LocalDateTime payDeadline;
        private LocalDateTime paidAt;
        private List<Item> items;
    }

    @Data
    public static class Item {
        private Long id;
        private Long orderId;
        private Long slotId;
        private int courtNo;
        private int startHour;
        private int priceCents;
        private String status;
        private LocalDateTime refundDeadline;
        private LocalDateTime refundRequestedAt;
        private LocalDateTime refundedAt;
        private LocalDateTime cancelledAt;
        private boolean refundable;
    }

    @Data
    public static class Payment {
        private String status;
        private int amountCents;
        private LocalDateTime paidAt;
    }

    @Data
    public static class Refund {
        private Long id;
        private Long orderId;
        private String requestId;
        private String status;
        private int amountCents;
        private LocalDateTime requestedAt;
        private LocalDateTime completedAt;
        private List<Long> reservationIds;
    }
}
