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
package inetsoft.sree.security;

import java.security.Principal;

/**
 * Wraps a {@link CheckPermissionStrategy} so that any wiz-authenticated principal (see
 * {@link SRPrincipal#isWizPrincipal(Principal)}) is granted every permission unconditionally,
 * regardless of {@link ResourceType}, without consulting the wrapped strategy.
 * <p>
 * This is wired into {@link CompositeSecurityProvider#create} so it is the single choke point for
 * wiz delegation: {@code SecurityEngine.checkPermission(...)} and every direct
 * {@code SecurityProvider.checkPermission(...)} caller elsewhere in the codebase (the EM access
 * gate in {@code DefaultAuthorizationFilter}, {@code ClusterController}, and roughly two dozen more
 * {@code web/admin/**} call sites) all end up going through a {@code CompositeSecurityProvider}
 * instance, so they all see this behavior consistently.
 * <p>
 * <b>This is a deliberate, accepted trust boundary, not a defect (Redmine bug #76630, decided
 * "intended architecture, close as intended").</b> It rests on the assumption that any StyleBI
 * instance reachable via wiz-services is a backend-only deployment for that product: no direct,
 * non-wiz end-user session is ever served by the same instance concurrently. Under that
 * assumption, a wiz-tagged request bypassing per-user/per-org permission checks is harmless,
 * because there is no other tenant's data or session on the instance to protect the request
 * from. If that deployment assumption is ever violated -- i.e. a single StyleBI instance serves
 * both wiz-service traffic and direct end-user sessions -- then any wiz-authenticated request
 * (any subject, any role, any org, so long as the JWT is validly signed and correctly audienced;
 * see {@code WizServiceAuthenticationFilter}) would have effective EM-admin-level access
 * regardless of its JWT's actual role/org claims. As of bug #76630 this mechanism had been
 * independently rediscovered as an apparent bug at least 8 separate times since 2026-08-26 (most
 * recently via bug #76545) before being formally decided and closed as intended; this javadoc
 * exists so it is not rediscovered a 9th time. Do not narrow, gate, or "fix" this bypass without
 * a new, explicit product/security decision superseding #76630.
 * <p>
 * <b>Bug #83019: this bypass is unchanged for requests that present a verified wiz token.</b> The
 * fix enforces the #76630 assumption of "no direct end-user session shares the instance" instead of
 * narrowing the bypass: a verified token's principal is request-scoped ({@code
 * SUtil.VERIFIED_WIZ_PRINCIPAL_ATTR}), it is never written over a session that already holds a
 * non-wiz principal, and a wiz-tagged principal kept in a session is only used for {@code
 * /api/wiz/**} requests. A browser that shares the origin therefore keeps its own permissions.
 * <p>
 * <b>Narrow carve-out (Redmine bug #79486, product decision 2026-10-28, supersedes #76630 for
 * these two resources only).</b> The user-facing {@code VIEWSHEET_ACTION} permissions
 * {@code ShareBookmark} and {@code ShareToAll} are evaluated against the real user's grants even
 * for wiz principals, so an admin-configured deny is honored when a user shares a bookmark through
 * the plugin. This strategy itself is unchanged: {@code ViewsheetAssemblyAgentController} asks for
 * those two checks on a copy of the principal with the "wiz" tag removed. Every other permission
 * check keeps the bypass above.
 * <p>
 * <b>Second narrow carve-out (Redmine bug #79530).</b> The WRITE checks an agent save depends on
 * ({@code AbstractAssetEngine.setSheet}: WRITE on the sheet being overwritten, or on the parent
 * folder of a new one) are approved by the bypass, so a user with only READ could overwrite or
 * Save As through the plugin. The three agent save endpoints ({@code
 * WizUtil.requireSaveWritePermission}) therefore repeat those checks on a copy of the principal
 * with the "wiz" tag removed, and with the login check skipped because the copy no longer
 * satisfies it through the tag, before anything is written or any folder is created. The write
 * itself still runs as the wiz principal.
 * <p>
 * <b>Third narrow carve-out (Redmine bug #80497, user decision 2026-11-09, supersedes #76630
 * for these two toolbar actions only).</b> The Viewer toolbar actions {@code Export} and
 * {@code ExportExpandComponents} are evaluated against the real user's grants on the wiz agent
 * export path ({@code ViewsheetAssemblyAgentController.export}), so an admin-configured deny is
 * honored for {@code export_viewsheet}: a user without Export is refused, and a user without
 * ExportExpandComponents gets the layout-matched export, as in the Viewer. The check runs on
 * {@code WizUtil.toolbarCheckPrincipal} (wiz tag removed, login check skipped, because a toolbar
 * action, unlike VIEWSHEET_ACTION, requires {@code SecurityEngine.isLogin}); the export itself
 * still runs as the wiz principal. This strategy is unchanged, and the shared
 * {@code VSExportService} (also called with wiz principals by the script image, visualization and
 * Wiz portal export paths) is deliberately not gated. The Wiz portal dashboard export controllers
 * are not covered by this carve-out.
 * <p>
 * <b>Fourth narrow carve-out (Redmine bug #81326, supersedes #80172 for bookmark creation and
 * overwrite only).</b> The {@code VIEWSHEET_ACTION} permission {@code Bookmark} (EM: "Open and
 * Create Bookmark") is checked server-side by the Viewer when a bookmark is created or
 * overwritten ({@code VSBookmarkService.checkAddBookmark}), and the bypass approved that check
 * for plugin calls. {@code ViewsheetAssemblyAgentController} therefore evaluates it on a copy of
 * the principal with the "wiz" tag removed, before any write, for {@code create_bookmark} and
 * {@code update_bookmark} (override, re-add and the "(Home)" bookmark). This strategy is
 * unchanged.
 * <p>
 * <b>Fifth narrow carve-out (Redmine bug #82413, supersedes #76630 for the dashboard
 * email, share and schedule paths only).</b> The plugin endpoints that email, share or schedule a
 * dashboard without a paired session ({@code WizDashboardDeliveryService}, {@code
 * WizScheduleService}) evaluate, on {@code WizUtil.toolbarCheckPrincipal} (wiz tag removed, login
 * check skipped), the real user's grants for: a read of the dashboard, the Viewer {@code Email} and
 * {@code ExportExpandComponents} toolbar actions, the {@code Schedule} portal tab and scheduler
 * access, the schedule options, and the {@code SHARE} target. Ownership of a schedule task is
 * decided by comparing the caller's identity with the task owner, never by the security provider,
 * so a user can change and delete only their own tasks. Redmine #82563: listing and reading show
 * the tasks the portal Schedule page lists for the user, through
 * {@code ScheduleService.filterPortalVisible} and the task folder read right, both evaluated on
 * the same de-tagged principal. Redmine #82615: a schedule task is saved through the portal
 * Schedule tab's own save ({@code ScheduleTaskService}) on the de-tagged principal, so its
 * permission checks are those of the real user. The other work still runs as the wiz
 * principal. This strategy is unchanged, and the native wiz email and share controllers
 * ({@code WizEmailController}, {@code WizShareController}) are not covered by this carve-out.
 * <p>
 * <b>Recorded decision: no further carve-outs beyond those above (Redmine bugs #80171, #80172;
 * decision: documented, not narrowed).</b> The toolbar action {@code PageNavigation} (Undo/Redo)
 * and the bookmark action {@code OpenBookmark} stay under the bypass. StyleBI's own server path
 * does not check {@code PageNavigation} for undo/redo: it is only a Viewer UI hint produced by
 * {@code CoreLifecycleService.getPermissions} for runtime viewsheets. It does not check
 * {@code OpenBookmark} at all either, which is likewise only a UI hint.
 */
public class WizDelegatingCheckPermissionStrategy implements CheckPermissionStrategy {
   public WizDelegatingCheckPermissionStrategy(CheckPermissionStrategy delegate) {
      this.delegate = delegate;
   }

   @Override
   public boolean checkPermission(Principal principal, ResourceType type, String resource,
                                  ResourceAction action)
   {
      if(SRPrincipal.isWizPrincipal(principal)) {
         return true;
      }

      return delegate.checkPermission(principal, type, resource, action);
   }

   private final CheckPermissionStrategy delegate;
}
