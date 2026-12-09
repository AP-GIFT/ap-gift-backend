package com.apgift.common.web;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Caller details used for rate limiting, session lists and audit events. The IP is the
 * direct remote address; forwarded headers are only trusted when Spring's
 * server.forward-headers-strategy is configured for a known reverse proxy.
 */
public record ClientInfo(String ipAddress, String userAgent) {

    public static ClientInfo from(HttpServletRequest request) {
        String agent = request.getHeader("User-Agent");
        if (agent != null && agent.length() > 255) {
            agent = agent.substring(0, 255);
        }
        String ip = request.getRemoteAddr();
        if (ip != null && ip.length() > 45) {
            ip = ip.substring(0, 45);
        }
        return new ClientInfo(ip == null ? "unknown" : ip, agent);
    }
}
