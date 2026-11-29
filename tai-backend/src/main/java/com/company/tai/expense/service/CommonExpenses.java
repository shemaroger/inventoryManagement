package com.company.tai.expense.service;

import java.util.List;
import java.util.Map;

// Everyday expenses of a building-materials trader, by expense account code — offered in the
// "What was it for?" dropdown until the business's own history takes over.
final class CommonExpenses {

    private CommonExpenses() {}

    static final Map<String, List<String>> BY_CATEGORY = Map.ofEntries(
            Map.entry("5300", List.of("Shop rent", "Warehouse rent", "Office rent")),
            Map.entry("5310", List.of("Monthly staff salaries", "Casual workers", "Overtime and bonuses", "Staff lunch")),
            Map.entry("5320", List.of("Electricity (Cash Power)", "Water (WASAC)")),
            Map.entry("5330", List.of("Moto delivery", "Taxi / transport for staff", "Truck hire for delivery", "Bus fare")),
            Map.entry("5335", List.of("Fuel — delivery truck", "Fuel — motorcycle", "Fuel — generator", "Fuel — forklift")),
            Map.entry("5340", List.of("Truck service", "Tyres", "Vehicle spare parts", "Motorcycle repair")),
            Map.entry("5345", List.of("Offloading a delivery — casual workers", "Loading customer orders", "Loading and offloading at the warehouse")),
            Map.entry("5350", List.of("Stationery", "Printer paper and ink", "Receipt books", "Office cleaning supplies")),
            Map.entry("5360", List.of("Internet subscription", "Phone airtime", "Mobile data bundles")),
            Map.entry("5370", List.of("Bank charges", "Mobile money charges", "Bank transfer fees")),
            Map.entry("5380", List.of("Trading licence", "Local government fees", "RRA fines and penalties")),
            Map.entry("5390", List.of("Radio advert", "Flyers and posters", "Signboard")),
            Map.entry("5400", List.of("Accountant fees", "Legal fees", "Audit fees")),
            Map.entry("5410", List.of("Security guard", "Cleaning services", "Cleaning materials")),
            Map.entry("5420", List.of("Vehicle insurance", "Stock and building insurance")),
            Map.entry("5430", List.of("Shop repairs", "Plumbing repairs", "Electrical repairs", "Painting"))
    );
}
