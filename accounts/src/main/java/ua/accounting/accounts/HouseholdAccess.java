package ua.accounting.accounts;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.*;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.ContentCachingResponseWrapper;

@Component
@Order(1)
public class HouseholdAccess extends OncePerRequestFilter {
  final Identity identity;
  final JdbcTemplate db;
  final TransactionTemplate transactions;

  public HouseholdAccess(Identity identity, JdbcTemplate db, TransactionTemplate transactions) {
    this.identity = identity;
    this.db = db;
    this.transactions = transactions;
  }

  protected void doFilterInternal(
      HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws ServletException, IOException {
    String path = req.getServletPath();
    if (java.util.Set.of(
                "/identity/register",
                "/identity/login",
                "/identity/logout",
                "/identity/me",
                "/identity/invite")
            .contains(path)
        || path.equals("/health")) {
      chain.doFilter(req, res);
      return;
    }
    Identity.Person p;
    try {
      p = identity.user(req.getHeader("Authorization"));
    } catch (ResponseStatusException ex) {
      res.sendError(401);
      return;
    }
    var buffered = new ContentCachingResponseWrapper(res);
    try {
      transactions.executeWithoutResult(
          tx -> {
            db.execute("set local role finance_client");
            db.queryForMap(
                "select set_config('finance.uid',?,true) as u,set_config('finance.house',?,true) as"
                    + " h,set_config('finance.owner',?,true) as o",
                Long.toString(p.id()),
                Long.toString(p.household()),
                Boolean.toString(p.owner()));
            try {
              chain.doFilter(req, buffered);
            } catch (ServletException ex) {
              if (ex.getCause() instanceof org.springframework.dao.DataAccessException failure)
                throw failure;
              throw new IllegalStateException(ex);
            } catch (IOException ex) {
              throw new IllegalStateException(ex);
            }
            if (buffered.getStatus() >= 400) tx.setRollbackOnly();
          });
    } catch (org.springframework.dao.DataAccessException ex) {
      buffered.reset();
      if (ex.getMostSpecificCause() instanceof java.sql.SQLException sql
          && "42501".equals(sql.getSQLState()))
        buffered.sendError(403, "Немає права змінювати цей запис");
      else
        buffered.sendError(400, "Запис недоступний або має суперечливі дані");
    }
    buffered.copyBodyToResponse();
  }
}
