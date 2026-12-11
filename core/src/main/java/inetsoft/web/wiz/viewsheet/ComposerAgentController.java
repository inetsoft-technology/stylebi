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
package inetsoft.web.wiz.viewsheet;

import inetsoft.web.wiz.pairing.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The agent's endpoints for a Composer pairing (Bug #82242): one code connects the whole Composer
 * browser tab, with or without open sheets, and lasts until that tab is reloaded or closed.
 *
 * <p>A Composer session edits nothing itself. Through it the agent opens and creates sheets
 * ({@code /sheet/open}, {@code /viewsheet/create}, {@code /worksheet/create} accept its token as
 * {@code fromSessionToken}) and attaches to the sheet tabs already open on the page; each sheet
 * then has its own sheet session. Every sheet endpoint refuses a Composer token.
 */
@RestController
public class ComposerAgentController {
   @Autowired
   public ComposerAgentController(SheetAgentFeature feature, SheetJoinService joinService,
                                  SheetSessionService sessions, SheetOpenService openService,
                                  SheetAgentBroadcastService broadcast)
   {
      this.feature = feature;
      this.joinService = joinService;
      this.sessions = sessions;
      this.openService = openService;
      this.broadcast = broadcast;
   }

   /**
    * A joined sheet, as the sheet join endpoints describe one.
    *
    * @param connectionMode always {@code PAIRED}: a Composer pairing never yields a viewer session
    */
   public record SheetSessionInfo(String sessionToken, String runtimeId, String ownerIdentity,
                                  String sheetType, String sheetLabel, String connectionMode) {}

   /**
    * The join response: the sheet join's fields for the Composer session, plus the session for
    * the sheet the user had focused when they minted, when there was one.
    */
   public record ComposerJoinResponse(String sessionToken, String runtimeId, String ownerIdentity,
                                      String sheetType, EditorContext editorContext,
                                      String sheetLabel, Integer concurrentSessionCount,
                                      String connectionMode, SheetSessionInfo focusedSheet) {}

   public record JoinRequest(String code) {}

   @PostMapping("/api/wiz/v1/agent/composer/join")
   public ComposerJoinResponse join(@RequestParam(required = false) String code,
                                    @RequestBody(required = false) JoinRequest body,
                                    Principal user)
      throws PairingException
   {
      requireEnabled();
      String theCode = code != null ? code : body == null ? null : body.code();
      SheetJoinService.ComposerJoinOutcome outcome = joinService.joinComposer(theCode, user);
      JoinSession session = outcome.session();
      SheetSessionInfo focused = null;

      if(outcome.focusedSheet() != null) {
         JoinSession sheet = outcome.focusedSheet().session();
         focused = new SheetSessionInfo(sheet.sessionToken(), sheet.runtimeId(),
                                        sheet.ownerIdentity(),
                                        sheet.sheetType().name().toLowerCase(),
                                        outcome.focusedSheet().sheetLabel(),
                                        sheet.connectionMode().name());
      }

      return new ComposerJoinResponse(session.sessionToken(), session.runtimeId(),
                                      session.ownerIdentity(), "composer", null, "Composer", 1,
                                      session.connectionMode().name(), focused);
   }

   /**
    * Whether the Composer session is live: the plugin's liveness probe. {@code socketConnected}
    * is false while the tab's connection is gone and a reconnect may still re-point it.
    */
   @GetMapping("/api/wiz/v1/agent/composer/{sessionToken}/status")
   public Map<String, Object> status(@PathVariable String sessionToken, Principal user)
      throws PairingException
   {
      requireEnabled();
      JoinSession session = requireComposer(sessionToken, user);
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("live", true);
      body.put("sessionToken", session.sessionToken());
      body.put("runtimeId", session.runtimeId());
      body.put("sheetType", "composer");
      body.put("ownerIdentity", session.ownerIdentity());
      body.put("socketConnected", !sessions.isComposerDisconnected(sessionToken));
      return body;
   }

   @PostMapping("/api/wiz/v1/agent/composer/{sessionToken}/keep-alive")
   public Map<String, Boolean> keepAlive(@PathVariable String sessionToken, Principal user)
      throws PairingException
   {
      requireEnabled();

      if(sessions.touchComposer(sessionToken, PairingUtil.identityKey(user)) == null) {
         throw notLive(sessionToken);
      }

      return Map.of("alive", true);
   }

   /**
    * The agent's sign of life (about every 30 s, whether or not it is working). Records when the
    * agent was last seen so the Composer can end a pairing whose agent is gone; does not touch
    * the session's idle TTL. A session that is not live answers like {@link #keepAlive}.
    */
   @PostMapping("/api/wiz/v1/agent/composer/{sessionToken}/heartbeat")
   public Map<String, Boolean> heartbeat(@PathVariable String sessionToken, Principal user)
      throws PairingException
   {
      requireEnabled();

      if(!sessions.heartbeatComposer(sessionToken, PairingUtil.identityKey(user))) {
         throw notLive(sessionToken);
      }

      return Map.of("alive", true);
   }

   /**
    * Ends the Composer session only. Sheet sessions opened through it are separate and stay.
    */
   @PostMapping("/api/wiz/v1/agent/composer/{sessionToken}/detach")
   public Map<String, Boolean> detach(@PathVariable String sessionToken, Principal user)
      throws PairingException
   {
      requireEnabled();
      JoinSession session = requireComposer(sessionToken, user);
      sessions.close(sessionToken);

      if(!sessions.hasComposerSessionOn(session.socketSessionId(), sessionToken)) {
         try {
            broadcast.sendComposerAgentActive(session.socketSessionId(), false, null);
         }
         catch(Exception ignore) {
            // best-effort, the session is closed either way
         }
      }

      return Map.of("detached", true);
   }

   /** The sheet tabs open in the paired Composer tab. */
   @GetMapping("/api/wiz/v1/agent/composer/{sessionToken}/sheets")
   public Map<String, Object> sheets(@PathVariable String sessionToken, Principal user)
      throws Exception
   {
      requireEnabled();
      List<SheetOpenService.OpenSheetTab> tabs;

      try {
         tabs = openService.listOpenSheets(sessionToken, user);
      }
      catch(IllegalArgumentException e) {
         throw new PairingException(e.getMessage(), e);
      }

      return Map.of("sheets", tabs);
   }

   /**
    * @param runtimeId the open sheet to attach to, as {@link #sheets} lists it
    * @param force     worksheets only: close a worksheet session already held on another
    *                  worksheet instead of refusing
    */
   public record AttachRequest(String runtimeId, Boolean force) {}

   /** Pairs the caller to a sheet tab already open in the paired Composer tab. */
   @PostMapping("/api/wiz/v1/agent/composer/{sessionToken}/attach")
   public SheetSessionInfo attach(@PathVariable String sessionToken,
                                  @RequestBody(required = false) AttachRequest body,
                                  Principal user)
      throws Exception
   {
      requireEnabled();
      JoinSession session;

      try {
         session = openService.attachOpenSheet(sessionToken, user,
                                               body == null ? null : body.runtimeId(),
                                               body != null && Boolean.TRUE.equals(body.force()));
      }
      catch(IllegalArgumentException e) {
         throw new PairingException(e.getMessage(), e);
      }

      String label = null;

      for(SheetOpenService.OpenSheetTab tab : openService.listOpenSheets(sessionToken, user)) {
         if(tab.runtimeId().equals(session.runtimeId())) {
            label = tab.label();
         }
      }

      return new SheetSessionInfo(session.sessionToken(), session.runtimeId(),
                                  session.ownerIdentity(), session.sheetType().name().toLowerCase(),
                                  label, session.connectionMode().name());
   }

   private JoinSession requireComposer(String token, Principal user) throws PairingException {
      JoinSession session = sessions.peekComposer(token, PairingUtil.identityKey(user));

      if(session == null) {
         throw notLive(token);
      }

      return session;
   }

   private PairingException notLive(String token) {
      if(SheetSessionService.COMPOSER_CLOSED.equals(sessions.endedReason(token))) {
         return new PairingException(PairingException.Kind.SESSION_EXPIRED,
                                     SheetJoinService.COMPOSER_CLOSED_TEXT);
      }

      return SheetSessionService.notLive(sessions, token,
         "Invalid or expired Composer session: " + token + ". Ask the user to click the link " +
         "icon in the Composer toolbar for a new code and run connect_sheet with it.");
   }

   private void requireEnabled() {
      if(!feature.isEnabled()) {
         throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Sheet agent pairing is disabled");
      }
   }

   @ExceptionHandler(PairingException.class)
   public ResponseEntity<Map<String, String>> handlePairingException(PairingException e) {
      HttpStatus status = switch(e.getKind()) {
         case SESSION_EXPIRED -> HttpStatus.NOT_FOUND;
         case USER_MISMATCH, FEATURE_DISABLED, VIEWER_MODE -> HttpStatus.FORBIDDEN;
         case RATE_LIMITED -> HttpStatus.TOO_MANY_REQUESTS;
         case INTERNAL -> HttpStatus.INTERNAL_SERVER_ERROR;
         default -> HttpStatus.BAD_REQUEST;
      };

      Map<String, String> body = new LinkedHashMap<>();
      body.put("error", e.getMessage());
      body.put("errorCode", e.getKind().name());
      return ResponseEntity.status(status).body(body);
   }

   private final SheetAgentFeature feature;
   private final SheetJoinService joinService;
   private final SheetSessionService sessions;
   private final SheetOpenService openService;
   private final SheetAgentBroadcastService broadcast;
}
