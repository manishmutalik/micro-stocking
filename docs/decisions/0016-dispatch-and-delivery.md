# 0016. Dispatch and delivery: when stockists are chosen, how trips are booked

- Status: Accepted
- Date: 2026-12-21
- Rules: DSP-01 to DSP-07, DLV-01 to DLV-05, INV-04, OPS-01, OPS-03

## Context

Step 5 builds modules 5 (dispatch) and 6 (delivery), the stockist app's pack and handover screens and
the ops console's dispatch board and exceptions inbox. A few things the handover leaves open had to be
settled to build them.

## Decision

1. **The stockist is chosen at checkout, provisionally.** Stock must be held before payment (INV-04),
   and a hold belongs to one stockist, so dispatch ranks stockists (DSP-01) and plans any split
   (DSP-02) when the order is placed. The assignments stay `PROVISIONAL` until `OrderPaid`, which
   makes them `ASSIGNED`. Orders no longer store a stockist; dispatch owns that choice.
2. **One reservation per order per stockist.** A split order has one hold per part. Reassigning a
   part (DSP-03, ops override) moves its hold to the new stockist; a stockist who doesn't hold the
   stock can't take it.
3. **Pack deadline = plan time = same-day cut-off.** All three equal the slot start minus
   `dispatch.planLeadMinutes` (60, decided by Manish on 2026-12-21). With the 6–9 pm window, orders
   close at 5 pm, stockists pack by 5 pm and trips are planned at 5 pm. A part packed after its slot
   is planned gets its own trip straight away; express orders are planned when packed.
4. **DSP-01 weights are settings.** Distance 30 %, fair share 50 %, reliability 20 %
   (`dispatch.weight*Pct`); reliability is on-time packing × latest count accuracy, 1.0 with no
   history. The score breakdown is stored on every assignment for ops.
5. **Carrier choice (DSP-06) counts trips over 7 days per city.** The cheapest carrier that stays at
   or under `carrier.maxSharePct` wins; when every carrier would pass the cap (the first trips of a
   week) the one with the lowest share does. Carriers booked by hand count as dearest.
6. **Delivery owns carriers; dispatch asks through a port.** `dispatch.api.CarrierQuotes` is
   implemented by delivery, so delivery depends on dispatch and never the other way round.
7. **The exceptions inbox is shared.** Like the audit log, `shared.api.exceptions.ExceptionsInbox` is
   called directly by any module in the same transaction as the problem; one open entry per kind and
   reference. Ops close entries only with a reason (OPS-01), written to the audit log.
8. **A test carrier for demos and tests.** `FakeCarrierAdapter` is an API carrier with quotes, signed
   webhooks and a `POST /carriers/fake/simulate` endpoint for ops. Porter, Borzo and Shadowfax are
   booked by hand through `ManualCarrierAdapter` until they grant API access (DLV-05).

## Consequences

- Unpaid orders hold a provisional place in a stockist's slot capacity until the hold expires.
- A part packed late travels alone even when another late part goes to the same area; grouping late
  parts is left for when volumes show it matters.
- The fair-share rule spreads orders evenly from the first day (300-order simulation: each of three
  stockists gets 100 ± 10).
- The backend's test carrier runs inside the backend rather than calling `tools/fake-carrier` over
  HTTP as step 1 planned, because the hosted demo has no fake-carrier service. Its webhook format
  follows the tool's (signed body, event IDs). Pointing a `CarrierAdapter` at the tool, or at a real
  carrier, is a new adapter that must pass `CarrierAdapterContractTest`.
