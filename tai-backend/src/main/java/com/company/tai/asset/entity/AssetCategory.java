package com.company.tai.asset.entity;

// Kinds of fixed asset, with the usual useful life (straight-line, in months) suggested when one
// is registered. Land isn't depreciated.
public enum AssetCategory {
    LAND("Land", null),
    BUILDINGS("Buildings", 240),
    VEHICLES("Vehicles", 48),
    MACHINERY("Machinery and equipment", 48),
    FURNITURE("Furniture and fittings", 48),
    COMPUTERS("Computers and IT equipment", 24),
    OTHER("Other", 48);

    public final String label;
    public final Integer defaultLifeMonths;

    AssetCategory(String label, Integer defaultLifeMonths) {
        this.label = label;
        this.defaultLifeMonths = defaultLifeMonths;
    }
}
