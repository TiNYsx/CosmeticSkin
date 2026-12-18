# NativePackets inbound order (CosmeticsCore) - why the guard exists

Observed 2026-11-25 on Paper 26.3-262, CosmeticsCore 1.3.16, NativePackets 0.1.15 (adapter paper-26.3).

- Symptom: "Connection Lost - Invalid move player packet received" shortly after joining or while moving.
- Vanilla rule: a second position packet before the next `ServerboundClientTickEndPacket` disconnects the player
  (`receivedPositionThisTick`, reset only by ClientTickEnd). NaN positions were ruled out in the traces.
- Cause (traced with a pipeline tracer before/after the `nativepackets` handler): the wire order is correct, but NativePackets hands
  a listened-to packet (PosRot) on 35-50 ms late, so the ClientTickEnd that followed it arrives first.
- Only CosmeticsCore + NativePackets together trigger it; either alone does not. CosmeticSkin alone does not.
- Workaround: `NativePacketsOrderGuard` (config `compat.native-packets-order-guard`, AUTO) records the order before NativePackets and releases
  packets in that order after it. Needs one entry per occurrence: ClientTickEnd is a singleton, an identity map loses entries.
- Not verified: why NativePackets delays the packet. The proper fix belongs in NativePackets (report to its author).
- Remove the guard once NativePackets keeps the order itself.
