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
package inetsoft.web.wiz.pairing;

/**
 * A single-use authorization binding an agent pairing code to an open sheet runtime.
 *
 * @param editorContext the script/formula location this session is scoped to, or {@code null}
 *                      for a whole-sheet ("Connect to Claude" toolbar) grant
 * @param runtimeKind   what the minting node saw the runtime to be (Redmine #80547), derived
 *                      server-side at mint and never from a client field; {@code null} when the
 *                      runtime could not be resolved there. Defence in depth: lets the join gate a
 *                      session whose runtime it cannot resolve itself.
 * @param composer      for a {@link SheetType#COMPOSER} grant (Bug #82242), what the minting
 *                      Composer tab told the server about itself; {@code null} for a sheet grant
 */
public record PairingGrant(String code, String runtimeId, String ownerIdentity,
                           String socketSessionId, String socketUserName,
                           long createdAt, long ttlMillis,
                           SheetType sheetType, EditorContext editorContext,
                           RuntimeKind runtimeKind, ComposerScope composer) {
   /** What the runtime was when the code was minted. */
   public enum RuntimeKind { VIEWER, DESIGN }

   /**
    * What a Composer-scope grant carries beyond the socket and owner every grant has.
    *
    * @param tabId            a random id the Composer page generated when it loaded; it survives
    *                         a socket reconnect of the same page (so the page can re-point its
    *                         session, see {@code SheetSessionService#rebindComposer}) and is new
    *                         after a reload. Untrusted: it is only ever matched against sessions
    *                         of the same owner.
    * @param focusedRuntimeId the sheet the user was looking at when they minted, already checked
    *                         at mint to be a design runtime of the minting user; {@code null}
    *                         when no sheet was focused or the hint did not check out
    * @param focusedSheetType the type of {@code focusedRuntimeId}, {@code null} with it
    * @param browser          the browser's own principal from the STOMP mint; sheets the agent
    *                         opens or creates through the Composer session are opened as this
    *                         principal, as a sheet session uses its runtime's owner
    */
   public record ComposerScope(String tabId, String focusedRuntimeId, SheetType focusedSheetType,
                               java.security.Principal browser) {}

   /** A grant from before Composer-scope pairing: never a Composer grant. */
   public PairingGrant(String code, String runtimeId, String ownerIdentity,
                       String socketSessionId, String socketUserName,
                       long createdAt, long ttlMillis,
                       SheetType sheetType, EditorContext editorContext,
                       RuntimeKind runtimeKind)
   {
      this(code, runtimeId, ownerIdentity, socketSessionId, socketUserName, createdAt, ttlMillis,
           sheetType, editorContext, runtimeKind, null);
   }

   /** A grant that recorded nothing about its runtime (runtimeKind null). */
   public PairingGrant(String code, String runtimeId, String ownerIdentity,
                       String socketSessionId, String socketUserName,
                       long createdAt, long ttlMillis,
                       SheetType sheetType, EditorContext editorContext)
   {
      this(code, runtimeId, ownerIdentity, socketSessionId, socketUserName, createdAt, ttlMillis,
           sheetType, editorContext, null, null);
   }

   public boolean isExpired(long now) { return now - createdAt > ttlMillis; }
}
