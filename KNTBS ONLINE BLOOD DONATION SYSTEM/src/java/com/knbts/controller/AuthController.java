package com.knbts.controller;

import com.knbts.dao.UserDAO;
import com.knbts.model.User;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;

// ============================================================
// 
@WebServlet("/api/auth/login")
public class AuthController extends HttpServlet {

    private final UserDAO userDAO = new UserDAO();

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {

        String email    = request.getParameter("email");
        String password = request.getParameter("password");

        // Guard: reject empty inputs before touching the database
        if (email == null || password == null ||
                email.trim().isEmpty() || password.trim().isEmpty()) {
            response.sendRedirect(request.getContextPath() + "/index.html?error=missing_fields");
            return;
        }

        try {
            User user = userDAO.getUserByEmail(email.trim());

            if (user != null && user.login(password)) {

                // Invalidate any pre-existing session to prevent attribute bleed
                HttpSession old = request.getSession(false);
                if (old != null) {
                    old.invalidate();
                }
                HttpSession session = request.getSession(true);

                // Store both attribute names — existing dashboard controllers
                // use "user_id"; keeping "userId" as well costs nothing
                session.setAttribute("user_id", user.getUserId());
                session.setAttribute("userId",  user.getUserId());

                // Normalise role: handles DB values like "Admin", "admin",
                // "ADMIN", " ADMIN " — all become "ADMIN"
                String role = (user.getRole() != null)
                        ? user.getRole().trim().toUpperCase()
                        : "";
                session.setAttribute("role", role);

                // Safe first-name fallback
                String firstName = user.getFirstName();
                if (firstName == null || firstName.trim().isEmpty()) {
                    firstName = "User";
                }
                session.setAttribute("firstName", firstName);

                // ── Explicit role-based redirect ──────────────────────────────
                // switch prevents any unexpected role value from silently
                // landing on the wrong dashboard page
                String destination;
                switch (role) {
                    case "ADMIN":
                        destination = "/pages/admin-dashboard.html";
                        break;
                    case "DONOR":
                        destination = "/pages/donor-dashboard.html";
                        break;
                    case "RECIPIENT":
                        destination = "/pages/recipient-dashboard.html";
                        break;
                    default:
                        // Unknown role stored in DB — return clear error code
                        response.sendRedirect(
                            request.getContextPath() + "/index.html?error=unknown_role");
                        return;
                }

                response.sendRedirect(request.getContextPath() + destination);

            } else {
                response.sendRedirect(request.getContextPath() + "/index.html?error=failed");
            }

        } catch (Exception e) {
            e.printStackTrace();
            response.sendRedirect(request.getContextPath() + "/index.html?error=exception");
        }
    }
}
