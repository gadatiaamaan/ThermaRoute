package com.gadatiaamaan.thermaroute.risk;

/** How worried to be about a shipment, from the forecast chance that its medicine is ruined before delivery. */
public enum RiskLevel {
    /** Under 5%. */
    OK,
    /** 5% to 20%. */
    WATCH,
    /** 20% to 50%. */
    AT_RISK,
    /** 50% or more. */
    CRITICAL,
    /** It has already happened. */
    RUINED,
    DELIVERED;

    public static RiskLevel of(double chanceRuined) {
        if (chanceRuined >= 0.5) {
            return CRITICAL;
        }
        if (chanceRuined >= 0.2) {
            return AT_RISK;
        }
        if (chanceRuined >= 0.05) {
            return WATCH;
        }
        return OK;
    }

    /** Whether someone should look at the shipment now. */
    public boolean needsAction() {
        return this == AT_RISK || this == CRITICAL;
    }
}
