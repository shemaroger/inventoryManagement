-- Accumulated depreciation at depreciation_start. Straight-line spreads (depreciable - base) over
-- depreciation_months from there. Equal to opening_depreciation until the useful life or end
-- value is changed after depreciation has begun: then the schedule restarts from the first
-- month not yet charged, with everything charged so far as its base.
ALTER TABLE fixed_assets ADD COLUMN depreciation_base NUMERIC(18,2) NOT NULL DEFAULT 0;
UPDATE fixed_assets SET depreciation_base = opening_depreciation;
