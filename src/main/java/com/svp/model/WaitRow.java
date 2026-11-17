package com.svp.model;

/** A vendor waiting in line. */
public record WaitRow(long waitId, long appId, int vendorId, int windowId) { }
