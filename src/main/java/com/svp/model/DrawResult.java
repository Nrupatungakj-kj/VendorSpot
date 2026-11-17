package com.svp.model;

import java.util.List;

/** Summary of one draw. The same seed on the same applications always gives the same result. */
public record DrawResult(long seed, int selected, int waitlisted, int ineligible, List<Long> drawOrder) { }
