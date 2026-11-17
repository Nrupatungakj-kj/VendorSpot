package com.svp.dao;

/** Outcome of trying to hold a slot. */
public enum HoldResult {
    HELD,                   // success: a RESERVED permit now exists
    SLOT_TAKEN,             // someone else already holds this slot + shift
    VENDOR_ALREADY_HOLDS    // this vendor already holds another slot
}
