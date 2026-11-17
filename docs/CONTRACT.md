# The methods P1 provides (what teammates call)

All methods are `static`, open and close their own database connection, and throw `SQLException` on database problems.

| Method | Used by | Status |
|---|---|---|
| `SlotService.listSlots(Integer zoneId, Shift shift)` -> `List<SlotView>` (free/taken + demand level) | P2 "Find a Spot" | Task 2 |
| `DrawService.runDraw(int windowId, Integer adminId, Long seedOrNull)` -> `DrawResult` | P3 "Run draw" button | Task 4 |
| `WaitlistService.promoteForSlot(int slotId, Shift shift, Integer adminId)` -> `Optional<Long>` (promoted app id) | P3, after cancel/expire/revoke | Task 5 |
| `AuditService.log(entityType, entityId, oldStatus, newStatus, actorId, reason)` | everyone | done |

## Change from the earlier plan
The earlier plan said `promoteNext(zone, shift)`. A promotion must know WHICH slot became free, so the method is
`promoteForSlot(slotId, shift, adminId)`; it works out the zone itself.

## Planned for Day 2 (not part of today)
| Method | Used by |
|---|---|
| `ApplicationService.submit(int vendorId, int windowId, List<Choice> choices)` - checks: vendor VERIFIED, window OPEN, 1-3 distinct choices, slots exist, zone allows vending, no existing application | P2 "Apply" form |
| `ApplicationService.withdraw(long appId, int vendorId)` | P2 |
| `AllocationWindowService.open/close(...)` | P3 |
| JUnit versions of ConcurrencyDemo / DrawDemo | P4 / P1 |

## Reason codes used so far
`DRAWN_POSITION_<n>_CHOICE_<rank>`, `ALL_CHOICES_TAKEN`, `ALREADY_HOLDS_PERMIT`, `PROMOTED_FROM_WAITLIST`
