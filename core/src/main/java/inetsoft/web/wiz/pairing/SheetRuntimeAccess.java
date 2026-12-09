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

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.*;
import inetsoft.uql.XPrincipal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.security.Principal;

/**
 * Pairing-authorized runtime access. Bypasses the per-session SRPrincipal check in
 * WorksheetEngine/ViewsheetEngine.getSheet(). The caller (SheetJoinService) is responsible
 * for verifying the agent is the same logical user via a valid PairingGrant.
 *
 * <p>Uses SheetDirectAccessor (implemented by WorksheetEngine) so that unit tests can
 * mock the thin interface without triggering WorksheetEngine's static initializers.
 */
@Service
public class SheetRuntimeAccess {
   private static final Logger LOG = LoggerFactory.getLogger(SheetRuntimeAccess.class);

   private final SheetDirectAccessor worksheetAccessor;
   private final SheetDirectAccessor viewsheetAccessor;

   /**
    * Production constructor — Spring injects WorksheetService (WorksheetEngine) and
    * ViewsheetService (ViewsheetEngine), both of which implement SheetDirectAccessor.
    */
   @Autowired
   public SheetRuntimeAccess(WorksheetService worksheetService,
                              ViewsheetService viewsheetService)
   {
      if(!(worksheetService instanceof SheetDirectAccessor)) {
         throw new IllegalStateException(
            "WorksheetService (" + worksheetService.getClass().getName() +
            ") does not implement SheetDirectAccessor — " +
            "SheetRuntimeAccess cannot function without direct runtime access.");
      }

      if(!(viewsheetService instanceof SheetDirectAccessor)) {
         throw new IllegalStateException(
            "ViewsheetService (" + viewsheetService.getClass().getName() +
            ") does not implement SheetDirectAccessor — " +
            "SheetRuntimeAccess cannot function without direct runtime access.");
      }

      this.worksheetAccessor = (SheetDirectAccessor) worksheetService;
      this.viewsheetAccessor = (SheetDirectAccessor) viewsheetService;
   }

   /**
    * Package-private constructor for unit tests — accepts SheetDirectAccessor mocks directly.
    */
   SheetRuntimeAccess(SheetDirectAccessor worksheetAccessor,
                       SheetDirectAccessor viewsheetAccessor)
   {
      this.worksheetAccessor = worksheetAccessor;
      this.viewsheetAccessor = viewsheetAccessor;
   }

   /** Why a sheet operation refuses a Composer session token (Bug #82242). */
   public static final String COMPOSER_SESSION_TEXT =
      "This is a Composer session, which connects the Composer but no sheet. Open or attach a " +
      "sheet first (open_viewsheet, open_worksheet, create_viewsheet, create_worksheet or " +
      "attach_open_sheet) and use that sheet's session.";

   /**
    * Fetch the RuntimeSheet for pairing-authorized access, bypassing matches().
    * Touches the runtime (access(true)) and audits the access.
    *
    * @throws PairingException if the runtime is not found or wrong type for the sheetType.
    */
   public RuntimeSheet getSheetForPairing(SheetType sheetType, String runtimeId,
                                           Principal agentUser)
      throws PairingException
   {
      RuntimeSheet sheet = switch (sheetType) {
         case WORKSHEET -> getWorksheetForPairing(runtimeId, agentUser);
         case VIEWSHEET -> getViewsheetForPairing(runtimeId, agentUser);
         // A Composer session (Bug #82242) names no runtime: refuse it cleanly, never NPE.
         case COMPOSER -> throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
                                                      COMPOSER_SESSION_TEXT);
      };

      grantOwnershipBypass(sheet == null ? null : sheet.getUser(), runtimeId, agentUser);
      return sheet;
   }

   /**
    * Grants the same bypass from a runtime id alone, for callers that never resolve the sheet.
    *
    * <p>Several wiz services take {@code runtimeId} straight from the pairing session and hand it
    * to a composer service, which re-resolves it and enforces ownership. Those paths need the flag
    * just as much as the resolving ones, and marking only inside {@link #getSheetForPairing} left
    * them broken — chart region properties still failed while chart aesthetics worked.
    *
    * <p>The owner lookup is side-effect free, so this does not touch or audit the runtime.
    */
   public void grantOwnershipBypass(SheetType sheetType, String runtimeId, Principal agentUser)
      throws PairingException
   {
      grantOwnershipBypass(getRuntimeOwner(sheetType, runtimeId), runtimeId, agentUser);
   }

   /**
    * Marks the agent principal so {@code WorksheetEngine.getSheet} will accept it for this runtime.
    *
    * <p>Bypassing {@code matches()} here is not enough on its own. A wiz service that delegates to
    * a <em>composer</em> service passes it {@code runtimeId} plus the agent principal, and that
    * service re-resolves the sheet through {@code getSheet}, which enforces
    * {@code rs.matches(user)} — full {@code Principal} equality, session id included. The agent
    * principal is rebuilt from the JWT while the owner is the browser-session principal, so the two
    * are never equal objects. The result was that reads worked and every write failed with
    * {@code InvalidUserException}, which made a paired session look healthy right up to the first
    * mutation.
    *
    * <p>The flag is set here rather than where the principal is built, so it is granted only to an
    * agent that has resolved a specific runtime it demonstrably shares a logical identity with —
    * not to every wiz request. It mirrors the existing {@code supportLogin} hatch, which is read in
    * exactly the same two ownership checks and nothing else.
    *
    * <p>A null owner earns no bypass: it cannot be verified, and {@code getSheet} only enforces
    * ownership when the runtime has a user, so there is nothing to bypass.
    */
   private void grantOwnershipBypass(Principal owner, String runtimeId, Principal agentUser)
      throws PairingException
   {
      if(owner == null || !(agentUser instanceof XPrincipal agent)) {
         return;
      }

      if(!PairingUtil.sameLogicalUser(owner, agentUser)) {
         LOG.warn("Pairing runtime access: runtime not owned by agent (id={}, agent={})",
                  runtimeId, PairingUtil.label(agentUser));
         throw new PairingException(PairingException.Kind.USER_MISMATCH,
                                    "Pairing code does not belong to this user");
      }

      agent.setProperty(PAIRED_AGENT, "true");
   }

   /**
    * Property name recognised by {@code WorksheetEngine}'s ownership checks, alongside
    * {@code supportLogin}. Kept distinct from {@code supportLogin} so an agent bypass is never
    * confused with a support-staff login, and so anything gated on the latter does not silently
    * apply to agents.
    */
   public static final String PAIRED_AGENT = "pairedAgent";

   /**
    * Return the owner principal of the runtime with the given id on this node, or null if the
    * runtime is not in this node's cache (expired / never opened / hosted on another node) or
    * has no associated user. Side-effect free: does not touch or audit the runtime.
    *
    * <p>Used by SheetJoinService to verify, at join time, that the joining agent is the same
    * logical user as the runtime's owner — the pairing path otherwise bypasses the per-session
    * matches() check (see {@link #getSheetForPairing}).
    */
   public Principal getRuntimeOwner(SheetType sheetType, String runtimeId) {
      RuntimeSheet rs = getRuntimeSheetDirect(sheetType, runtimeId);
      return rs == null ? null : rs.getUser();
   }

   /**
    * Return the runtime with the given id on this node, or null if it is not in this node's
    * cache (expired / never opened / hosted on another node) or is not of the expected
    * {@code sheetType}. Side-effect free: does not touch/audit the runtime and does not grant
    * the {@link #PAIRED_AGENT} ownership bypass — unlike {@link #getSheetForPairing}, which is
    * throw-on-not-found and audits/bypasses because its callers are about to read or write
    * through the runtime.
    *
    * <p>Exists so a caller that only wants to know "is this runtime here right now" (as
    * {@link #getRuntimeOwner} already does) can share that exact tolerant lookup with another
    * best-effort use (e.g. {@code SheetJoinService.resolveSheetLabel}) instead of falling back to
    * {@link #getSheetForPairing}'s fatal semantics for what is supposed to be the same runtime —
    * two different answers to the identical question is itself a defect, not a feature of having
    * two methods.
    */
   public RuntimeSheet getRuntimeSheetDirect(SheetType sheetType, String runtimeId) {
      return switch (sheetType) {
         case WORKSHEET -> worksheetAccessor.getSheetDirect(runtimeId);
         case VIEWSHEET -> viewsheetAccessor.getSheetDirect(runtimeId);
         case COMPOSER -> null;
      };
   }

   /**
    * Refreshes only the heartbeat of a paired runtime that is resident on this node
    * ({@code access(false)}), so an idle paired session is not reaped by the heartbeat timeout.
    *
    * <p>Deliberately does nothing else: it does not reset the idle clock (the server's idle limit
    * stays the safety net for an abandoned runtime), does not mutate or render, does not grant the
    * {@link #PAIRED_AGENT} bypass, and looks the runtime up in local memory only, so it can neither
    * create a copy of another node's runtime nor revive one that was disposed.
    *
    * @throws PairingException SESSION_EXPIRED if the runtime is not local or is the wrong type.
    */
   public void keepAlive(SheetType sheetType, String runtimeId) throws PairingException {
      SheetDirectAccessor accessor = switch(sheetType) {
         case WORKSHEET -> worksheetAccessor;
         case VIEWSHEET -> viewsheetAccessor;
         case COMPOSER -> throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
                                                      COMPOSER_SESSION_TEXT);
      };
      RuntimeSheet rs = accessor.getSheetLocal(runtimeId);
      boolean typeOk = sheetType == SheetType.WORKSHEET ? rs instanceof RuntimeWorksheet
                                                         : rs instanceof RuntimeViewsheet;

      if(!typeOk) {
         String label = sheetType == SheetType.WORKSHEET ? "Worksheet" : "Viewsheet";
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED,
                                    label + " runtime not found or expired: " + runtimeId);
      }

      rs.access(false);
   }

   private RuntimeWorksheet getWorksheetForPairing(String runtimeId, Principal agentUser)
      throws PairingException
   {
      RuntimeSheet rs = worksheetAccessor.getSheetDirect(runtimeId);

      if(rs == null) {
         LOG.warn("Pairing runtime access: worksheet runtime not found (id={}, user={})",
                  runtimeId, PairingUtil.label(agentUser));
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED, "Worksheet runtime not found or expired: " + runtimeId);
      }

      if(!(rs instanceof RuntimeWorksheet rws)) {
         LOG.warn("Pairing runtime access: not a worksheet runtime (id={}, user={})",
                  runtimeId, PairingUtil.label(agentUser));
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED, "Worksheet runtime not found or expired: " + runtimeId);
      }

      rs.access(true);
      LOG.info("Pairing worksheet runtime access granted (id={}, agent={})",
               runtimeId, PairingUtil.label(agentUser));
      return rws;
   }

   private RuntimeViewsheet getViewsheetForPairing(String runtimeId, Principal agentUser)
      throws PairingException
   {
      RuntimeSheet rs = viewsheetAccessor.getSheetDirect(runtimeId);

      if(rs == null) {
         LOG.warn("Pairing runtime access: viewsheet runtime not found (id={}, user={})",
                  runtimeId, PairingUtil.label(agentUser));
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED, "Viewsheet runtime not found or expired: " + runtimeId);
      }

      if(!(rs instanceof RuntimeViewsheet rvs)) {
         LOG.warn("Pairing runtime access: not a viewsheet runtime (id={}, user={})",
                  runtimeId, PairingUtil.label(agentUser));
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED, "Viewsheet runtime not found or expired: " + runtimeId);
      }

      rs.access(true);
      LOG.info("Pairing viewsheet runtime access granted (id={}, agent={})",
               runtimeId, PairingUtil.label(agentUser));
      return rvs;
   }
}
