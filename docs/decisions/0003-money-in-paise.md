# 0003. Money as integer paise, percentages as basis points, half-up rounding

- Status: Accepted
- Date: 2026-12-16
- Rules: PAY-01, STF-03

## Decision

- `Money` is a Kotlin value class over a `Long` count of paise. JSON carries the paise number
  (`17900` for ₹179). Arithmetic uses exact operations that throw on overflow.
- Rates (commission, TDS, carrier share, quality thresholds) are `BasisPoints` (9% = 900), stored the
  same way in the `settings` table.
- `Money.percentOf(rate)` rounds half a paisa away from zero (`RoundingMode.HALF_UP`). This is the
  one rounding rule; if finance needs another (for example for GST lines), add a separate, named
  function rather than changing this one.
- Database money columns are `bigint ..._paise`. The front end only formats amounts (`formatInr`)
  and never calculates them (STF-03).

## Consequences

No floating point anywhere money flows. Allocation of a total across lines (where rounding
remainders must be distributed) will be added with the payments module.
