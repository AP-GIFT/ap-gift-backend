package com.apgift.quotations.job;

import com.apgift.quotations.provider.ServiceType;

/**
 * Preparation work for a custom order. Mug artwork is designed internally (MUG_DESIGN) and printed by an external
 * provider (MUG_PRINTING) only after the customer approved the current design. Cakes are outsourced; bouquets and
 * other customization may be internal or outsourced.
 */
public enum JobType {
    MUG_DESIGN(false, false),
    MUG_PRINTING(true, true),
    CAKE_PREPARATION(true, false),
    FLOWER_PREPARATION(false, false),
    OTHER_CUSTOMIZATION(false, false);

    private final boolean providerRequired;
    private final boolean designApprovalRequired;

    JobType(boolean providerRequired, boolean designApprovalRequired) {
        this.providerRequired = providerRequired;
        this.designApprovalRequired = designApprovalRequired;
    }

    public boolean providerRequired() {
        return providerRequired;
    }

    public boolean acceptsProviderServiceType(ServiceType serviceType) {
        return switch (this) {
            case MUG_DESIGN -> false;
            case MUG_PRINTING -> serviceType == ServiceType.MUG_PRINTING;
            case CAKE_PREPARATION -> serviceType == ServiceType.CAKE_PREPARATION;
            case FLOWER_PREPARATION -> serviceType == ServiceType.FLOWER_PREPARATION;
            case OTHER_CUSTOMIZATION -> serviceType == ServiceType.OTHER;
        };
    }

    public boolean designApprovalRequired() {
        return designApprovalRequired;
    }

    /** Internal design work may start before the order is confirmed; everything else waits for confirmation. */
    public boolean needsConfirmedOrder() {
        return this != MUG_DESIGN;
    }
}
