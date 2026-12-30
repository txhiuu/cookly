package com.cookly.admin.service;

import com.cookly.admin.dto.AdminDashboardSummaryResponse;

/**
 * Administrative dashboard analytics aggregation facade.
 */
public interface AdminDashboardService {

    AdminDashboardSummaryResponse getSummary(int queueLimit);
}
