package com.svp.model;

/** One row of the "Find a Spot" table. */
public record SlotView(int slotId, int zoneId, String zoneName, String slotNo,
                       Shift shift, boolean taken, String demandLevel) { }
