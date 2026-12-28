package dev.donjoy.dto;

import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 读接口的投影。场次查询不向外暴露占位人的身份和订单。 */
public final class VenueViews {
    private VenueViews() {}

    @Data
    public static class Sport {
        private Long id;
        private String name;
    }

    @Data
    public static class Venue {
        private Long id;
        private Long sportId;
        private String sport;
        private String name;
        private String area;
        private String address;
        private BigDecimal longitude;
        private BigDecimal latitude;
        private String imageUrl;
        private boolean demo;
        private int courts;
    }

    @Data
    public static class Change {
        private Long sportId;
        private String name;
        private String area;
        private String address;
        private BigDecimal longitude;
        private BigDecimal latitude;
        private String imageUrl;
        private Boolean enabled;
    }

    @Data
    public static class Invalidation {
        private Long id;
        private Long venueId;
    }

    public static class Nearby extends Venue {
        @lombok.Getter @lombok.Setter
        private double distanceMeters;
    }

    @Data
    public static class Court {
        private Long id;
        private Long venueId;
        private int courtNo;
    }

    @Data
    public static class Slot {
        private Long id;
        private Long venueId;
        private Long courtId;
        private int courtNo;
        private LocalDate playDate;
        private int startHour;
        private int priceCents;
        private boolean open;
        private LocalDateTime startTime;
        private LocalDateTime endTime;
        private LocalDateTime bookingDeadline;
        private LocalDateTime refundDeadline;
        private String status;
        private boolean bookable;
    }

    @Data
    public static class Availability {
        private Boolean open;
    }
}
