package org.smart.meal.pricing.web;

import org.smart.meal.pricing.PricingAdminService;
import org.smart.meal.pricing.StoreSyncResponse;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Store synchronization on demand (administrators only, see SecurityConfig). Synchronous: the response is the
 * outcome of the run; a sync takes from seconds to a minute (rate-limited requests to the source).
 */
@RestController
@RequestMapping("/api/v1/admin/pricing/stores")
class StoreSyncController {

    private final PricingAdminService admin;

    StoreSyncController(PricingAdminService admin) {
        this.admin = admin;
    }

    @PostMapping("/{storeCode}/sync")
    StoreSyncResponse sync(@PathVariable String storeCode) {
        return admin.syncNow(storeCode);
    }
}
