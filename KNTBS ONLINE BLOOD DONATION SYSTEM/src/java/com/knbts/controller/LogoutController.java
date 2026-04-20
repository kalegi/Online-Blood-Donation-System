package com.knbts.controller;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;

@WebServlet("/api/auth/logout")
public class LogoutController extends HttpServlet {

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        
        // 1. Grab the current session (the 'false' means don't create a new one if it's missing)
        HttpSession session = request.getSession(false);
        
        // 2. If a session exists, shred it completely!
        if (session != null) {
            session.invalidate();
        }
        
        // 3. Send them back to the login/home screen
        response.sendRedirect(request.getContextPath() + "/index.html");
    }
}