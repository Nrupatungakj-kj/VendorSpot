package com.svp.model;

import java.time.LocalDate;

/** An allocation window: applications are collected, then one draw is run. */
public record Window(int windowId, String name, String status, LocalDate permitStart, LocalDate permitEnd) { }
