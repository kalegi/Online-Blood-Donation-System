package com.knbts.controller;

import com.knbts.dao.Databaseconnection;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.io.PrintWriter;
import java.sql.*;


@WebServlet({"/api/blood/search", "/api/recipient/requests", "/api/recipient/profile"})
public class RecipientSystemController extends HttpServlet {

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        response.setContentType("application/json");
        PrintWriter out = response.getWriter();
        String path = request.getServletPath();
        HttpSession session = request.getSession(false);

        if (session == null || session.getAttribute("user_id") == null) {
            response.setStatus(401);
            return;
        }

        try (Connection conn = Databaseconnection.getConnection()) {
            if (path.contains("/search")) {
                out.print(searchBlood(conn, request));
            } else if (path.contains("/requests")) {
                int userId = (int) session.getAttribute("user_id");
                out.print(fetchRequests(conn, userId));
            }
        } catch (Exception e) {
            out.print("{\"error\":\"" + e.getMessage().replace("\"", "'") + "\"}");
        }
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        response.setContentType("application/json");
        PrintWriter out = response.getWriter();

        // Null session guard
        HttpSession session = request.getSession(false);
        if (session == null || session.getAttribute("user_id") == null) {
            response.setStatus(401);
            out.print("{\"status\":\"error\", \"message\":\"Session expired. Please log in again.\"}");
            return;
        }

        int userId = (int) session.getAttribute("user_id");
        String action = request.getParameter("action");

        try (Connection conn = Databaseconnection.getConnection()) {

            // ── CANCEL a blood request ──────────────────────────────────────
            if ("cancel".equals(action)) {
                String reqIdStr = request.getParameter("requestId");
                if (reqIdStr == null || reqIdStr.trim().isEmpty()) {
                    out.print("{\"status\":\"error\", \"message\":\"Missing requestId.\"}");
                    return;
                }
                int requestId = Integer.parseInt(reqIdStr);

                // Security: verify request belongs to this user and is still PENDING
                String checkSql = "SELECT status FROM blood_requests WHERE request_id=? AND user_id=?";
                try (PreparedStatement ps = conn.prepareStatement(checkSql)) {
                    ps.setInt(1, requestId);
                    ps.setInt(2, userId);
                    ResultSet rs = ps.executeQuery();
                    if (!rs.next()) {
                        out.print("{\"status\":\"error\", \"message\":\"Request not found.\"}");
                        return;
                    }
                    String currentStatus = rs.getString("status");
                    if (!"PENDING".equalsIgnoreCase(currentStatus)) {
                        out.print("{\"status\":\"error\", \"message\":\"Only PENDING requests can be cancelled. " +
                                  "This request is already " + currentStatus + ".\"}");
                        return;
                    }
                }

                // All checks passed — cancel it
                String cancelSql = "UPDATE blood_requests SET status='CANCELLED' WHERE request_id=? AND user_id=?";
                try (PreparedStatement ps = conn.prepareStatement(cancelSql)) {
                    ps.setInt(1, requestId);
                    ps.setInt(2, userId);
                    ps.executeUpdate();
                }
                out.print("{\"status\":\"success\"}");
                return;
            }

            // ── SUBMIT a new blood request ──────────────────────────────────
            String sql = "INSERT INTO blood_requests " +
                    "(user_id, blood_type, units, urgency, required_date, patient_ref, notes, status) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING')";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, userId);
                ps.setString(2, request.getParameter("bloodType"));
                ps.setInt(3, Integer.parseInt(request.getParameter("units")));
                ps.setString(4, request.getParameter("urgency"));
                ps.setString(5, request.getParameter("requiredDate"));
                ps.setString(6, request.getParameter("patientRef"));
                ps.setString(7, request.getParameter("notes"));
                ps.executeUpdate();
                out.print("{\"status\":\"success\"}");
            }

        } catch (Exception e) {
            out.print("{\"status\":\"error\", \"message\":\"" +
                    e.getMessage().replace("\"", "'") + "\"}");
        }
    }

    // SQL injection fix: PreparedStatement with ? placeholders
    private String searchBlood(Connection conn, HttpServletRequest req) throws SQLException {
        String type     = req.getParameter("bloodType");
        String location = req.getParameter("county");

        boolean filterType     = type     != null && !type.trim().isEmpty() && !type.equals("All Types");
        boolean filterLocation = location != null && !location.trim().isEmpty() && !location.equals("All Counties");

        String sql = "SELECT c.center_id, c.name, c.county, c.latitude, c.longitude, " +
                     "       i.blood_type, i.units " +
                     "FROM blood_centers c " +
                     "LEFT JOIN blood_inventory i ON c.center_id = i.center_id " +
                     "WHERE c.is_active = 1";

        if (filterType)     sql += " AND i.blood_type = ?";
        if (filterLocation) sql += " AND c.county LIKE ?";

        StringBuilder sb = new StringBuilder("[");
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int idx = 1;
            if (filterType)     ps.setString(idx++, type);
            if (filterLocation) ps.setString(idx,   "%" + location + "%");

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    if (sb.length() > 1) sb.append(",");
                    String lat       = rs.getString("latitude")   != null ? rs.getString("latitude")   : "0";
                    String lng       = rs.getString("longitude")  != null ? rs.getString("longitude")  : "0";
                    String bloodType = rs.getString("blood_type") != null ? rs.getString("blood_type") : "Out of Stock";
                    sb.append(String.format(
                        "{\"centerId\":%d,\"name\":\"%s\",\"county\":\"%s\",\"lat\":%s,\"lng\":%s," +
                        "\"bloodType\":\"%s\",\"units\":%d}",
                        rs.getInt("center_id"),
                        rs.getString("name").replace("\"", ""),
                        rs.getString("county"),
                        lat, lng, bloodType, rs.getInt("units")));
                }
            }
        }
        return sb.append("]").toString();
    }

    private String fetchRequests(Connection conn, int userId) throws SQLException {
        StringBuilder sb = new StringBuilder("[");
        String sql = "SELECT request_id, blood_type, units, urgency, required_date, status " +
                     "FROM blood_requests WHERE user_id=? ORDER BY created_at DESC";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                if (sb.length() > 1) sb.append(",");
                sb.append(String.format(
                    "{\"id\":%d,\"bloodType\":\"%s\",\"units\":%d," +
                    "\"urgency\":\"%s\",\"date\":\"%s\",\"status\":\"%s\"}",
                    rs.getInt("request_id"), rs.getString("blood_type"),
                    rs.getInt("units"),      rs.getString("urgency"),
                    rs.getString("required_date"), rs.getString("status")));
            }
        }
        return sb.append("]").toString();
    }
}
