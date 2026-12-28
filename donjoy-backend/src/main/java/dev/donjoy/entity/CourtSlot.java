package dev.donjoy.entity;

import lombok.Data;
import java.time.LocalDate;

@Data
public class CourtSlot {
    private Long id;
    private Long venueId;
    private Long courtId;
    private LocalDate playDate;
    private int startHour;
    private int priceCents;
    private boolean open;
}
