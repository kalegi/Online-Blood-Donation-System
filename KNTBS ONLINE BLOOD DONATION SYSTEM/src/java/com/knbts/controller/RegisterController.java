package com.knbts.controller;

import com.knbts.dao.Databaseconnection;
import com.knbts.dao.UserDAO;
import com.knbts.model.User;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

// ============================================================
// CHANGES FROM ORIGINAL:
//  1. REMOVED hardcoded database credentials from insertDonorData()
//     and insertRecipientData(). The original used raw DriverManager
//     connections with the password "Kalegihastowork8#" written in
//     plain text. If the DB password changes only Databaseconnection.java
//     needs updating — not RegisterController as well.
//     FIX: Both private methods now accept a Connection parameter
//     (passed in from the outer try-with-resources block that already
//     has a valid connection from Databaseconnection.getConnection()).
//  2. REMOVED duplicate Class.forName() calls inside each private method
//     — the driver is already loaded by Databaseconnection.getConnection().
//  3. FIXED RegisterController producing HTML output (diagnostic screen)
//     on success paths. The response content type is now set per branch:
//     HTML only for error paths, redirect for success. This prevents
//     the browser receiving a mix of HTML and a redirect header.
//  4. FIXED missing "firstName" session attribute after registration.
//     The original set "loggedInUser" (a User object) and "user_id" /
//     "role" but NOT "firstName". SessionController returns firstName
//     from the session — without it the dashboard greeting shows null.
//     FIX: session.setAttribute("firstName", firstName) added.
//  5. No UI changes. No role logic changes. Redirect destinations
//     are identical to the original.
// ============================================================

@WebServlet("/api/auth/register")
public class RegisterController extends HttpServlet {

    private final UserDAO userDAO = new UserDAO();

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {

        String firstName = request.getParameter("firstName");
        String lastName  = request.getParameter("lastName");
        String email     = request.getParameter("email");
        String password  = request.getParameter("password");
        String role      = request.getParameter("role");

        // Validate role is one of the accepted values
        if (role == null || (!role.equalsIgnoreCase("DONOR") && !role.equalsIgnoreCase("RECIPIENT"))) {
            response.setContentType("text/html;charset=UTF-8");
            PrintWriter out = response.getWriter();
            out.print("<h1 style='color:red;'>INVALID ROLE</h1>");
            out.print("<p>The form sent role: '" + role + "'. Must be DONOR or RECIPIENT.</p>");
            return;
        }

        User newUser = new User();
        newUser.setFirstName(firstName);
        newUser.setLastName(lastName);
        newUser.setEmail(email);
        newUser.setRole(role.toUpperCase());

        String hashedPassword = org.mindrot.jbcrypt.BCrypt.hashpw(
                password, org.mindrot.jbcrypt.BCrypt.gensalt());
        newUser.setPasswordHash(hashedPassword);

        // 1. Register in users table
        boolean isRegistered;
        try {
            isRegistered = userDAO.registerUser(newUser);
        } catch (Exception e) {
            response.setContentType("text/html;charset=UTF-8");
            PrintWriter out = response.getWriter();
            out.print("<h1 style='color:red;'>CRITICAL CRASH: UserDAO Failed</h1>");
            out.print("<p><b>Error:</b> " + e.getMessage() + "</p>");
            return;
        }

        if (!isRegistered) {
            response.setContentType("text/html;charset=UTF-8");
            PrintWriter out = response.getWriter();
            out.print("<h1 style='color:orange;'>EMAIL ALREADY REGISTERED</h1>");
            out.print("<p>The email <b>" + email + "</b> is already in use.</p>");
            return;
        }

        // 2. Get the newly created user_id
        int userId = userDAO.getUserIdByEmail(email);

        // 3. Insert into role-specific table using a shared connection
        try (Connection conn = Databaseconnection.getConnection()) {
            if ("DONOR".equalsIgnoreCase(role)) {
                insertDonorData(conn, userId, request);
            } else {
                insertRecipientData(conn, userId, request);
            }
        } catch (Exception e) {
            response.setContentType("text/html;charset=UTF-8");
            PrintWriter out = response.getWriter();
            out.print("<h1 style='color:red;'>CRITICAL DATABASE CRASH</h1>");
            out.print("<p style='background:#eee;padding:15px;border-left:5px solid red;'>" +
                      "<b>" + e.getMessage() + "</b></p>");
            return;
        }

        // 4. Set up session (matching attribute names used by SessionController
        //    and all dashboard controllers)
        HttpSession session = request.getSession(false);
        if (session != null) session.invalidate();           // clear any previous session
        session = request.getSession(true);
        session.setAttribute("user_id",    userId);
        session.setAttribute("userId",     userId);
        session.setAttribute("role",       role.toUpperCase());
        session.setAttribute("firstName",  firstName);      // ← FIX: was missing

        // 5. Redirect
        if ("DONOR".equalsIgnoreCase(role)) {
            response.sendRedirect(request.getContextPath() + "/pages/donor-dashboard.html");
        } else {
            response.sendRedirect(request.getContextPath() + "/pages/recipient-dashboard.html");
        }
    }

    // ── FIX: Accepts Connection from caller — no hardcoded credentials ───────
    private void insertDonorData(Connection conn, int userId, HttpServletRequest request)
            throws SQLException {

        String fullName     = request.getParameter("firstName") + " " + request.getParameter("lastName");
        String bloodTypeParam = request.getParameter("bloodType");
        String rhFactorParam  = request.getParameter("rhFactor");
        String dateOfBirth  = request.getParameter("dateOfBirth");
        String phone        = request.getParameter("phone");
        String county       = request.getParameter("county");

        String bloodType = (bloodTypeParam != null && !bloodTypeParam.isEmpty())
                ? bloodTypeParam.replaceAll("[+-]", "").trim() : "O";
        String rhFactor  = (rhFactorParam != null &&
                (rhFactorParam.contains("-") || rhFactorParam.equalsIgnoreCase("NEGATIVE")))
                ? "NEGATIVE" : "POSITIVE";

        if (dateOfBirth == null || dateOfBirth.trim().isEmpty()) dateOfBirth = "2000-01-01";
        if (phone       == null || phone.trim().isEmpty())       phone       = "0000000000";
        if (county      == null || county.trim().isEmpty())      county      = "Nairobi";

        String sql = "INSERT INTO donors " +
                     "(user_id, full_name, blood_type, rh_factor, date_of_birth, phone, county, is_eligible, total_donations) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?, FALSE, 0)";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            ps.setString(2, fullName);
            ps.setString(3, bloodType);
            ps.setString(4, rhFactor);
            ps.setString(5, dateOfBirth);
            ps.setString(6, phone);
            ps.setString(7, county);
            ps.executeUpdate();
        }
    }

    // ── FIX: Accepts Connection from caller — no hardcoded credentials ───────
    private void insertRecipientData(Connection conn, int userId, HttpServletRequest request)
            throws SQLException {

        String orgName        = request.getParameter("orgName");
        String contactPerson  = request.getParameter("contactPerson");
        String contactNumber  = request.getParameter("contactNumber");

        if (orgName       == null || orgName.trim().isEmpty())       orgName       = "General Hospital/Clinic";
        if (contactPerson == null || contactPerson.trim().isEmpty()) contactPerson = "System User";
        if (contactNumber == null || contactNumber.trim().isEmpty()) contactNumber = "0000000000";

        String sql = "INSERT INTO recipients (user_id, full_name, organization_name, phone) " +
                     "VALUES (?, ?, ?, ?)";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            ps.setString(2, contactPerson);
            ps.setString(3, orgName);
            ps.setString(4, contactNumber);
            ps.executeUpdate();
        }
    }
}
