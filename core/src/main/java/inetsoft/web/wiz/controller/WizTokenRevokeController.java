/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package inetsoft.web.wiz.controller;

import inetsoft.web.wiz.security.WizServiceAuthenticationFilter;
import inetsoft.web.wiz.security.WizTokenDenylist;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Lets an MCP plugin revoke its own bearer token server-side on logout (bug #82841). The request
 * is authenticated by {@link WizServiceAuthenticationFilter} like any other /api/wiz call.
 */
@RestController("wizTokenRevokeController")
@RequestMapping("/api/wiz")
public class WizTokenRevokeController {
   /**
    * POST /api/wiz/v1/auth/revoke with the bearer token to revoke.
    */
   @PostMapping(value = "/v1/auth/revoke", produces = MediaType.APPLICATION_JSON_VALUE)
   public ResponseEntity<Map<String, Object>> revoke(HttpServletRequest request) {
      Object exp = request.getAttribute(WizServiceAuthenticationFilter.VERIFIED_TOKEN_EXPIRATION_ATTR);
      Object hash = request.getAttribute(WizServiceAuthenticationFilter.VERIFIED_TOKEN_HASH_ATTR);

      // Only a bearer token the filter itself verified may be revoked; a request that fell
      // through to a session carries no verified expiration or hash. The hash is the filter's
      // canonical one, so every re-encoded variant of the token is revoked with it.
      if(!(exp instanceof Date) || !(hash instanceof String)) {
         return ResponseEntity.status(401).build();
      }

      long expiresAt = ((Date) exp).getTime();
      WizTokenDenylist.revoke((String) hash, expiresAt);

      HttpSession session = request.getSession(false);

      if(session != null) {
         session.invalidate();
      }

      Map<String, Object> body = new LinkedHashMap<>();
      body.put("revoked", true);
      body.put("expiresAt", expiresAt);
      return ResponseEntity.ok(body);
   }
}
