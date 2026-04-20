package com.knbts.controller;

import com.knbts.dao.Databaseconnection;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.PrintWriter;
import java.sql.*;



@WebServlet({"/api/donor/stats", "/api/donor/appointments", "/api/donor/eligibility", "/api/donor/profile", "/api/donor/centers", "/api/donor/history"})
public class DonorSystemController extends HttpServlet {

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

        int userId = (int) session.getAttribute("user_id");

        try (Connection conn = Databaseconnection.getConnection()) {
            if      (path.contains("/stats"))        out.print(fetchStats(conn, userId));
            else if (path.contains("/appointments")) out.print(fetchAppointments(conn, userId));
            else if (path.contains("/history"))      out.print(fetchHistory(conn, userId));
            else if (path.contains("/profile"))      out.print(fetchProfile(conn, userId));
            else if (path.contains("/centers"))      out.print(fetchCenters(conn));
        } catch (Exception e) {
            out.print("{\"error\":\"" + e.getMessage() + "\"}");
        }
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {

        response.setContentType("application/json");
        PrintWriter out = response.getWriter();
        String path = request.getServletPath();
        HttpSession session = request.getSession(false);

        if (session == null || session.getAttribute("user_id") == null) {
            out.print("{\"status\":\"error\", \"message\":\"Unauthorized\"}");
            return;
        }
        int userId = (int) session.getAttribute("user_id");

        try (Connection conn = Databaseconnection.getConnection()) {

            // --- 1. PROFILE UPDATE ---
            if (path.contains("/profile")) {
                String name  = request.getParameter("name");
                String phone = request.getParameter("phone");
                String blood = request.getParameter("bloodType");
                String rh    = request.getParameter("rhFactor");

                String updateSql = "UPDATE donors SET full_name=?, phone=?, blood_type=?, rh_factor=? WHERE user_id=?";
                int rowsUpdated = 0;
                try (PreparedStatement ps = conn.prepareStatement(updateSql)) {
                    ps.setString(1, name); ps.setString(2, phone);
                    ps.setString(3, blood); ps.setString(4, rh);
                    ps.setInt(5, userId);
                    rowsUpdated = ps.executeUpdate();
                }
                if (rowsUpdated == 0) {
                    String insertSql = "INSERT INTO donors (user_id, full_name, phone, blood_type, rh_factor, is_eligible, total_donations) " +
                                       "VALUES (?, ?, ?, ?, ?, 0, 0)";
                    try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
                        ps.setInt(1, userId); ps.setString(2, name); ps.setString(3, phone);
                        ps.setString(4, blood); ps.setString(5, rh);
                        ps.executeUpdate();
                    }
                }
                session.setAttribute("firstName", name);
                out.print("{\"status\":\"success\"}");
            }

            // --- 2. APPOINTMENTS (book OR cancel) ---
            else if (path.contains("/appointments")) {

                String action = request.getParameter("action");

                // ── CANCEL an existing appointment ──────────────────────────
                if ("cancel".equals(action)) {
                    String apptIdStr = request.getParameter("appointmentId");
                    if (apptIdStr == null || apptIdStr.trim().isEmpty()) {
                        out.print("{\"status\":\"error\", \"message\":\"Missing appointmentId.\"}");
                        return;
                    }
                    int apptId = Integer.parseInt(apptIdStr);

                    // Security: verify the appointment belongs to this user
                    // and is still in a cancellable state
                    String checkSql = "SELECT status FROM appointments WHERE appointment_id=? AND user_id=?";
                    try (PreparedStatement ps = conn.prepareStatement(checkSql)) {
                        ps.setInt(1, apptId);
                        ps.setInt(2, userId);
                        ResultSet rs = ps.executeQuery();
                        if (!rs.next()) {
                            out.print("{\"status\":\"error\", \"message\":\"Appointment not found.\"}");
                            return;
                        }
                        String currentStatus = rs.getString("status");
                        if ("COMPLETED".equalsIgnoreCase(currentStatus)) {
                            out.print("{\"status\":\"error\", \"message\":\"Cannot cancel a completed appointment.\"}");
                            return;
                        }
                        if ("CANCELLED".equalsIgnoreCase(currentStatus)) {
                            out.print("{\"status\":\"error\", \"message\":\"This appointment is already cancelled.\"}");
                            return;
                        }
                    }

                    // All checks passed — cancel it
                    String cancelSql = "UPDATE appointments SET status='CANCELLED' WHERE appointment_id=? AND user_id=?";
                    try (PreparedStatement ps = conn.prepareStatement(cancelSql)) {
                        ps.setInt(1, apptId);
                        ps.setInt(2, userId);
                        ps.executeUpdate();
                    }
                    out.print("{\"status\":\"success\"}");
                    return;
                }

                // ── BOOK a new appointment ──────────────────────────────────
                int donorId = -1;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT donor_id FROM donors WHERE user_id=? LIMIT 1")) {
                    ps.setInt(1, userId);
                    ResultSet rs = ps.executeQuery();
                    if (rs.next()) donorId = rs.getInt("donor_id");
                }

                if (donorId == -1) {
                    out.print("{\"status\":\"error\", \"message\":\"Please save your Profile before booking.\"}");
                    return;
                }

                // 56-day cooldown check
                String cooldownSql = "SELECT DATEDIFF(CURDATE(), last_donation_date) AS days_since FROM donors WHERE user_id=? LIMIT 1";
                try (PreparedStatement ps = conn.prepareStatement(cooldownSql)) {
                    ps.setInt(1, userId);
                    ResultSet rs = ps.executeQuery();
                    if (rs.next()) {
                        String daysStr = rs.getString("days_since");
                        if (daysStr != null) {
                            int daysSince = Integer.parseInt(daysStr);
                            if (daysSince < 56) {
                                int daysLeft = 56 - daysSince;
                                out.print("{\"status\":\"error\", \"message\":\"You donated " + daysSince +
                                          " days ago. You must wait " + daysLeft + " more day(s) before donating again.\"}");
                                return;
                            }
                        }
                    }
                }

                // Duplicate pending appointment check
                String dupCheckSql = "SELECT COUNT(*) FROM appointments WHERE donor_id=? AND status IN ('SCHEDULED','PENDING')";
                try (PreparedStatement ps = conn.prepareStatement(dupCheckSql)) {
                    ps.setInt(1, donorId);
                    ResultSet rs = ps.executeQuery();
                    if (rs.next() && rs.getInt(1) > 0) {
                        out.print("{\"status\":\"error\", \"message\":\"You already have a scheduled appointment. " +
                                  "Please cancel it before booking a new one.\"}");
                        return;
                    }
                }

                // Insert appointment
                String sql = "INSERT INTO appointments (user_id, donor_id, center_id, appointment_date, time_slot, status) " +
                             "VALUES (?, ?, ?, ?, ?, 'SCHEDULED')";
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, userId);
                    ps.setInt(2, donorId);
                    ps.setInt(3, Integer.parseInt(request.getParameter("centerId")));
                    ps.setString(4, request.getParameter("date"));
                    ps.setString(5, request.getParameter("time"));
                    ps.executeUpdate();
                    out.print("{\"status\":\"success\"}");
                }
            }

            // --- 3. ELIGIBILITY QUESTIONNAIRE ---
            else if (path.contains("/eligibility")) {
                boolean elig      = Boolean.parseBoolean(request.getParameter("isEligible"));
                int     eligValue = elig ? 1 : 0;

                String updateSql = "UPDATE donors SET is_eligible=? WHERE user_id=?";
                int rowsUpdated = 0;
                try (PreparedStatement ps = conn.prepareStatement(updateSql)) {
                    ps.setInt(1, eligValue);
                    ps.setInt(2, userId);
                    rowsUpdated = ps.executeUpdate();
                }
                if (rowsUpdated == 0) {
                    String name = (String) session.getAttribute("firstName");
                    if (name == null) name = "Donor";
                    String insertSql = "INSERT INTO donors (user_id, full_name, is_eligible, total_donations, blood_type, rh_factor, phone) " +
                                       "VALUES (?, ?, ?, 0, 'Unknown', 'POSITIVE', 'N/A')";
                    try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
                        ps.setInt(1, userId);
                        ps.setString(2, name);
                        ps.setInt(3, eligValue);
                        ps.executeUpdate();
                    }
                }
                out.print("{\"status\":\"success\"}");
            }

        } catch (Exception e) {
            out.print("{\"status\":\"error\", \"message\":\"" + e.getMessage() + "\"}");
        }
    }

    // --- HELPER FETCH METHODS ---

    private String fetchCenters(Connection conn) throws SQLException {
        StringBuilder sb = new StringBuilder("[");
        String sql = "SELECT center_id, name, location FROM blood_centers WHERE is_active = 1";
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                if (sb.length() > 1) sb.append(",");
                sb.append(String.format("{\"id\":%d, \"name\":\"%s (%s)\"}",
                    rs.getInt("center_id"), rs.getString("name"), rs.getString("location")));
            }
        }
        return sb.append("]").toString();
    }

    private String fetchProfile(Connection conn, int userId) throws SQLException {
        String sql = "SELECT full_name, phone, blood_type, rh_factor FROM donors WHERE user_id=?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                return String.format("{\"name\":\"%s\", \"phone\":\"%s\", \"bloodType\":\"%s\", \"rhFactor\":\"%s\"}",
                    rs.getString("full_name"), rs.getString("phone"),
                    rs.getString("blood_type"), rs.getString("rh_factor"));
            }
            return "{\"name\":\"\", \"phone\":\"\", \"bloodType\":\"Unknown\", \"rhFactor\":\"\"}";
        }
    }

    private String fetchStats(Connection conn, int userId) throws SQLException {
        String sql = "SELECT total_donations, is_eligible, " +
                     "DATEDIFF(CURDATE(), last_donation_date) as days_since " +
                     "FROM donors WHERE user_id=? LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                int    total = rs.getInt("total_donations");
                String dStr  = rs.getString("days_since");
                int    days  = (dStr == null) ? 999 : Integer.parseInt(dStr);
                return String.format("{\"totalDonations\":%d, \"livesSaved\":%d, \"daysSince\":%d, \"isEligible\":%b}",
                    total, total * 3, days, rs.getInt("is_eligible") == 1);
            }
            return "{\"totalDonations\":0, \"livesSaved\":0, \"daysSince\":999, \"isEligible\":false}";
        }
    }

    // ADDED: Fetch completed donation history for the Donation History tab
    private String fetchHistory(Connection conn, int userId) throws SQLException {
        StringBuilder sb = new StringBuilder("[");
        String sql = "SELECT a.appointment_date, a.time_slot, a.status, c.name AS center_name, c.location " +
                     "FROM appointments a JOIN blood_centers c ON a.center_id = c.center_id " +
                     "WHERE a.user_id = ? AND a.status = 'COMPLETED' " +
                     "ORDER BY a.appointment_date DESC";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                if (sb.length() > 1) sb.append(",");
                sb.append(String.format(
                    "{\"date\":\"%s\", \"time\":\"%s\", \"center\":\"%s\", \"location\":\"%s\", \"status\":\"%s\"}",
                    rs.getString("appointment_date"),
                    rs.getString("time_slot"),
                    rs.getString("center_name"),
                    rs.getString("location"),
                    rs.getString("status")));
            }
        }
        return sb.append("]").toString();
    }

    // CHANGE: Added appointment_id to SELECT so frontend can pass it back for cancellation
    private String fetchAppointments(Connection conn, int userId) throws SQLException {
        StringBuilder sb = new StringBuilder("[");
        String sql = "SELECT a.appointment_id, a.appointment_date, a.time_slot, a.status, c.name as center_name " +
                     "FROM appointments a JOIN blood_centers c ON a.center_id = c.center_id " +
                     "WHERE a.user_id=? ORDER BY a.appointment_date DESC";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                if (sb.length() > 1) sb.append(",");
                sb.append(String.format(
                    "{\"appointmentId\":%d, \"date\":\"%s\", \"time\":\"%s\", \"status\":\"%s\", \"center\":\"%s\"}",
                    rs.getInt("appointment_id"),
                    rs.getString("appointment_date"),
                    rs.getString("time_slot"),
                    rs.getString("status"),
                    rs.getString("center_name")));
            }
        }
        return sb.append("]").toString();
    }
}
