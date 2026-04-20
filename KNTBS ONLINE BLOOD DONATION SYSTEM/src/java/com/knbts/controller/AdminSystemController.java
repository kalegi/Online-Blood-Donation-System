package com.knbts.controller;

import com.knbts.dao.Databaseconnection;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.PrintWriter;
import java.sql.*;

@WebServlet({"/api/admin/requests", "/api/admin/inventory", "/api/admin/donors", "/api/admin/dashboard-stats", "/api/admin/appointments", "/api/admin/appointments/confirm"})
public class AdminSystemController extends HttpServlet {

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
        response.setContentType("application/json");
        PrintWriter out = response.getWriter();
        String path = request.getServletPath();

        try (Connection conn = Databaseconnection.getConnection()) {
            if (path.contains("/inventory")) out.print(fetchInventory(conn));
            else if (path.contains("/donors")) out.print(fetchDonors(conn));
            else if (path.contains("/requests")) out.print(fetchRequests(conn));
            else if (path.contains("/dashboard-stats")) out.print(getStats(conn));
            else if (path.contains("/appointments")) out.print(fetchAppointments(conn));
        } catch (Exception e) {
            out.print("{\"error\": \"" + e.getMessage().replace("\"", "'") + "\"}");
        }
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
        response.setContentType("application/json");
        String path = request.getServletPath();

        try (Connection conn = Databaseconnection.getConnection()) {
            if (path.contains("/inventory")) {
                String type = request.getParameter("bloodType"); 
                int units = Integer.parseInt(request.getParameter("units"));
                int centerId = Integer.parseInt(request.getParameter("centerId")); 

                String upSql = "UPDATE blood_inventory SET units = units + ? WHERE blood_type = ? AND center_id = ?";
                try (PreparedStatement ps = conn.prepareStatement(upSql)) {
                    ps.setInt(1, units); ps.setString(2, type); ps.setInt(3, centerId);
                    if (ps.executeUpdate() == 0) {
                        String insSql = "INSERT INTO blood_inventory (center_id, blood_type, units) VALUES (?, ?, ?)";
                        try (PreparedStatement psIns = conn.prepareStatement(insSql)) {
                            psIns.setInt(1, centerId); psIns.setString(2, type); psIns.setInt(3, units);
                            psIns.executeUpdate();
                        }
                    }
                }
                response.getWriter().print("{\"status\":\"success\"}");
                
            } else if (path.contains("/requests")) {
                // FIXED: Isolated Request Approval & Inventory Deduction Logic
                String reqId = request.getParameter("requestId");
                String newStatus = request.getParameter("status");

                // 1. Get the current status and the exact units/type requested
                String checkSql = "SELECT status, blood_type, units FROM blood_requests WHERE request_id = ?";
                try (PreparedStatement psCheck = conn.prepareStatement(checkSql)) {
                    psCheck.setInt(1, Integer.parseInt(reqId));
                    ResultSet rs = psCheck.executeQuery();
                    
                    if (rs.next()) {
                        String currentStatus = rs.getString("status");
                        String bType = rs.getString("blood_type");
                        int reqUnits = rs.getInt("units");

                        // 2. If changing from PENDING to APPROVED, deduct the inventory first
                        if ("PENDING".equalsIgnoreCase(currentStatus) && "APPROVED".equalsIgnoreCase(newStatus)) {
                            // Deduct from any center that has enough stock (prevents negative inventory)
                            String dedSql = "UPDATE blood_inventory SET units = units - ? WHERE blood_type = ? AND units >= ? LIMIT 1";
                            try (PreparedStatement psDed = conn.prepareStatement(dedSql)) {
                                psDed.setInt(1, reqUnits);
                                psDed.setString(2, bType);
                                psDed.setInt(3, reqUnits);
                                
                                if (psDed.executeUpdate() == 0) {
                                    // Not enough blood! Stop the process and alert the admin.
                                    response.getWriter().print("{\"error\":\"Not enough " + bType + " blood in a single center to fulfill " + reqUnits + " units.\"}");
                                    return; 
                                }
                            }
                        }

                        // 3. If deduction succeeded (or if rejecting), update the request status
                        String sql = "UPDATE blood_requests SET status = ? WHERE request_id = ?";
                        try (PreparedStatement ps = conn.prepareStatement(sql)) {
                            ps.setString(1, newStatus);
                            ps.setInt(2, Integer.parseInt(reqId));
                            ps.executeUpdate();
                        }
                        response.getWriter().print("{\"status\":\"success\"}");
                    } else {
                        response.getWriter().print("{\"error\":\"Request not found.\"}");
                    }
                }
            } else if (path.contains("/appointments/confirm")) {
                // ADDED: Confirm a SCHEDULED donation → COMPLETED
                // Increments blood inventory at the appointment's center
                // Updates donor stats: total_donations, last_donation_date, is_eligible reset to 0 (cooldown)
                String apptIdStr = request.getParameter("appointmentId");
                if (apptIdStr == null || apptIdStr.trim().isEmpty()) {
                    response.getWriter().print("{\"status\":\"error\", \"message\":\"Missing appointmentId.\"}");
                    return;
                }
                int apptId = Integer.parseInt(apptIdStr);

                // 1. Fetch appointment details — verify it exists and is SCHEDULED
                String checkSql = "SELECT a.center_id, a.donor_id, a.user_id, a.status, d.blood_type " +
                                  "FROM appointments a LEFT JOIN donors d ON a.donor_id = d.donor_id " +
                                  "WHERE a.appointment_id = ?";
                try (PreparedStatement psCheck = conn.prepareStatement(checkSql)) {
                    psCheck.setInt(1, apptId);
                    ResultSet rs = psCheck.executeQuery();
                    if (!rs.next()) {
                        response.getWriter().print("{\"status\":\"error\", \"message\":\"Appointment not found.\"}");
                        return;
                    }
                    String currentStatus = rs.getString("status");
                    if (!"SCHEDULED".equalsIgnoreCase(currentStatus) && !"PENDING".equalsIgnoreCase(currentStatus)) {
                        response.getWriter().print("{\"status\":\"error\", \"message\":\"Only SCHEDULED or PENDING appointments can be confirmed.\"}");
                        return;
                    }
                    int centerId  = rs.getInt("center_id");
                    int donorId   = rs.getInt("donor_id");
                    String bType  = rs.getString("blood_type");
                    if (bType == null || bType.isEmpty()) bType = "Unknown";

                    // 2. Mark appointment as COMPLETED
                    try (PreparedStatement psUpd = conn.prepareStatement(
                            "UPDATE appointments SET status = 'COMPLETED' WHERE appointment_id = ?")) {
                        psUpd.setInt(1, apptId);
                        psUpd.executeUpdate();
                    }

                    // 3. Add 1 unit to blood_inventory at the appointment's center
                    try (PreparedStatement psInv = conn.prepareStatement(
                            "UPDATE blood_inventory SET units = units + 1 WHERE center_id = ? AND blood_type = ?")) {
                        psInv.setInt(1, centerId);
                        psInv.setString(2, bType);
                        if (psInv.executeUpdate() == 0) {
                            // Row didn't exist yet — insert it
                            try (PreparedStatement psIns = conn.prepareStatement(
                                    "INSERT INTO blood_inventory (center_id, blood_type, units) VALUES (?, ?, 1)")) {
                                psIns.setInt(1, centerId);
                                psIns.setString(2, bType);
                                psIns.executeUpdate();
                            }
                        }
                    }

                    // 4. Update donor record: increment total_donations, set last_donation_date, reset eligibility (cooldown)
                    if (donorId > 0) {
                        try (PreparedStatement psDonor = conn.prepareStatement(
                                "UPDATE donors SET total_donations = total_donations + 1, " +
                                "last_donation_date = CURDATE(), is_eligible = 0 WHERE donor_id = ?")) {
                            psDonor.setInt(1, donorId);
                            psDonor.executeUpdate();
                        }
                    }

                    response.getWriter().print("{\"status\":\"success\"}");
                }
            }
        } catch (Exception e) {
            response.getWriter().print("{\"status\":\"error\", \"message\":\"" + e.getMessage().replace("\"", "'") + "\"}");
        }
    }

    private String fetchInventory(Connection conn) throws SQLException {
        StringBuilder sb = new StringBuilder("[");
        String sql = "SELECT blood_type, SUM(units) as total FROM blood_inventory GROUP BY blood_type";
        try (Statement s = conn.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            while (rs.next()) {
                if (sb.length() > 1) sb.append(",");
                sb.append(String.format("{\"bloodType\":\"%s\", \"units\":%d}", rs.getString("blood_type"), rs.getInt("total")));
            }
        }
        return sb.append("]").toString();
    }

    private String fetchDonors(Connection conn) throws SQLException {
        StringBuilder sb = new StringBuilder("[");
        String sql = "SELECT full_name, blood_type, phone, last_donation_date, total_donations, is_eligible FROM donors";
        try (Statement s = conn.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            while (rs.next()) {
                if (sb.length() > 1) sb.append(",");
                sb.append(String.format("{\"name\":\"%s\", \"bloodType\":\"%s\", \"phone\":\"%s\", \"lastDonation\":\"%s\", \"total\":%d, \"eligibility\":\"%s\"}",
                    rs.getString("full_name"), rs.getString("blood_type"), rs.getString("phone"), 
                    rs.getString("last_donation_date") != null ? rs.getString("last_donation_date") : "Never",
                    rs.getInt("total_donations"), rs.getInt("is_eligible") == 1 ? "Active" : "Inactive"));
            }
        } catch (Exception e) { return "[]"; } 
        return sb.append("]").toString();
    }

    private String fetchRequests(Connection conn) throws SQLException {
        String sql = "SELECT r.request_id AS id, COALESCE(u.first_name, 'Hospital') AS hospitalName, r.blood_type, r.units, r.urgency, r.status, r.required_date AS date FROM blood_requests r LEFT JOIN users u ON r.user_id = u.user_id ORDER BY r.created_at DESC";
        StringBuilder sb = new StringBuilder("[");
        try (Statement s = conn.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            while (rs.next()) {
                if (sb.length() > 1) sb.append(",");
                sb.append(String.format("{\"id\":%d, \"hospitalName\":\"%s\", \"bloodType\":\"%s\", \"units\":%d, \"urgency\":\"%s\", \"status\":\"%s\", \"date\":\"%s\"}",
                    rs.getInt("id"), rs.getString("hospitalName"), rs.getString("blood_type"), rs.getInt("units"), rs.getString("urgency"), rs.getString("status"), rs.getString("date")));
            }
        } catch (Exception e) { return "[]"; }
        return sb.append("]").toString();
    }
    
    private String fetchAppointments(Connection conn) throws SQLException {
        
        StringBuilder sb = new StringBuilder("[");
        String sql = "SELECT a.appointment_id, a.center_id, a.appointment_date, a.time_slot, a.status, " +
                     "COALESCE(d.full_name, CONCAT(u.first_name, ' ', u.last_name), 'Unknown Donor') AS donor_name, " +
                     "COALESCE(d.blood_type, 'N/A') AS blood_type, " +
                     "COALESCE(bc.name, 'KNBTS Center') AS center_name " +
                     "FROM appointments a " +
                     "LEFT JOIN donors d ON a.donor_id = d.donor_id " +
                     "LEFT JOIN users  u ON a.user_id  = u.user_id " +
                     "LEFT JOIN blood_centers bc ON a.center_id = bc.center_id " +
                     "ORDER BY a.appointment_date DESC";
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                if (sb.length() > 1) sb.append(",");
                sb.append(String.format(
                    "{\"appointmentId\":%d, \"centerId\":%d, \"donorName\":\"%s\", \"date\":\"%s\", \"time\":\"%s\", \"center\":\"%s\", \"bloodType\":\"%s\", \"status\":\"%s\"}",
                    rs.getInt("appointment_id"),
                    rs.getInt("center_id"),
                    rs.getString("donor_name"),
                    rs.getString("appointment_date"),
                    rs.getString("time_slot") != null ? rs.getString("time_slot") : "",
                    rs.getString("center_name"),
                    rs.getString("blood_type"),
                    rs.getString("status")));
            }
        } catch (Exception e) { return "[]"; }
        return sb.append("]").toString();
    }

    private String getStats(Connection conn) throws SQLException {
        int d = 0, u = 0, r = 0;
        int[] types = {0,0,0,0}; 
        int[] trends = {10, 25, 18, 40}; 

        try (Statement s = conn.createStatement()) {
            try {
                ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM donors WHERE is_eligible = 1"); 
                if (rs.next()) d = rs.getInt(1);
            } catch(Exception ignored){}
            
            try {
                ResultSet rs = s.executeQuery("SELECT SUM(units) FROM blood_inventory"); 
                if (rs.next()) u = rs.getInt(1);
            } catch(Exception ignored){}
            
            try {
                ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM blood_requests WHERE status='PENDING'"); 
                if (rs.next()) r = rs.getInt(1);
            } catch(Exception ignored){}
            
            try {
                ResultSet rs = s.executeQuery("SELECT blood_type, SUM(units) FROM blood_inventory GROUP BY blood_type");
                while(rs.next()){
                    String t = rs.getString(1); int q = rs.getInt(2);
                    if(t != null) {
                        if(t.contains("A") && !t.contains("B")) types[0] += q; 
                        else if(t.contains("O")) types[1] += q;
                        else if(t.contains("B") && !t.contains("A")) types[2] += q; 
                        else if(t.contains("AB")) types[3] += q;
                    }
                }
            } catch(Exception ignored){}
        }
        return String.format("{\"donors\":%d, \"units\":%d, \"requests\":%d, \"types\":[%d,%d,%d,%d], \"trends\":[%d,%d,%d,%d]}", 
            d, u, r, types[0], types[1], types[2], types[3], trends[0], trends[1], trends[2], trends[3]);
    }
}