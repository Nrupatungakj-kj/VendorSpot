package com.svp.model;

/** One ranked choice on an application: a slot and a shift. */
public record Choice(int slotId, Shift shift) { }
