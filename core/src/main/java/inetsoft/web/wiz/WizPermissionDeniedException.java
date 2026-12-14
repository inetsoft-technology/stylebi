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
package inetsoft.web.wiz;

import inetsoft.sree.security.ResourceAction;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetPermissionException;
import inetsoft.uql.viewsheet.internal.WizUtil;
import inetsoft.util.Catalog;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * A wiz request refused for lack of permission, carrying what the caller needs to tell the user
 * what is missing and who can fix it.
 *
 * <p>It is the one shape a wiz permission denial takes on the wire (HTTP 403, see {@link
 * #toBody()}), so wiz-services can pass the reason on to the model instead of the opaque
 * {@code Forbidden} the wiz controllers answer with otherwise.
 *
 * <p>Unchecked, and a {@link java.lang.SecurityException}: {@code WizControllerErrorHandler}
 * already answers that type with 403, so a denial raised deep in a service needs no {@code throws}
 * clause and still never surfaces as a 500.
 *
 * <p>What a denial may say is deliberately narrow. It names the missing permission and who grants
 * it, never an internal path and never another user: a caller that probes an asset it does not own
 * must not learn whose it is, or that it exists.
 */
public class WizPermissionDeniedException extends SecurityException {
   /** Stable, machine-readable reason. The text in {@link #getMessage()} may be reworded; this may not. */
   public enum Code {
      /** The asset is a conversation's working copy and belongs to a different user. */
      NOT_YOURS,
      /** The user lacks the Visual Composer action (Dashboard, Data Worksheet). */
      ACTION_DENIED,
      /** The user lacks the Physical Table action, so cannot add a database table to a worksheet. */
      PHYSICAL_TABLE_DENIED,
      /** The user lacks the Free Form SQL action, so cannot add or edit a SQL query table. */
      FREE_FORM_SQL_DENIED,
      /** The user cannot write into a folder, for example to save a chart there. */
      FOLDER_WRITE_DENIED,
      ENTRY_READ_DENIED,
      ENTRY_WRITE_DENIED,
      ENTRY_DELETE_DENIED
   }

   /** Who can fix the denial. */
   public enum Actor {
      /** An administrator of Wiz, in the Wiz portal's Authorization page. */
      WIZ_ADMIN("wiz_admin"),
      /** An administrator of StyleBI, in the Enterprise Manager. */
      STYLEBI_ADMIN("stylebi_admin"),
      /** Nobody: the user starts over or does something else. */
      NONE("none");

      Actor(String wire) {
         this.wire = wire;
      }

      public String wire() {
         return wire;
      }

      private final String wire;
   }

   public WizPermissionDeniedException(Code code, String message, Actor actor, String where,
                                       List<Map<String, String>> required,
                                       Map<String, String> resource)
   {
      super(message);
      this.code = code;
      this.actor = actor;
      this.where = where;
      this.required = required == null ? List.of() : List.copyOf(required);
      this.resource = resource == null ? null : Map.copyOf(resource);
   }

   /**
    * A conversation's working copy that the caller did not create. Says nothing about the
    * owner or the asset, and tells the model not to retry or look for a way around it.
    */
   public static WizPermissionDeniedException notYours() {
      return new WizPermissionDeniedException(
         Code.NOT_YOURS,
         "This resource is not available to you. Start a new analysis instead of reusing it. " +
            "Retrying will not help.",
         Actor.NONE, null, null, null);
   }

   /** The user lacks the Visual Composer actions that building a chart or worksheet needs. */
   public static WizPermissionDeniedException actionDenied() {
      return new WizPermissionDeniedException(
         Code.ACTION_DENIED,
         "You do not have the Visual Composer permission this action needs. Ask a StyleBI " +
            "administrator to grant your role the Dashboard and Data Worksheet actions in " +
            "Enterprise Manager (Settings > Security > Actions > Visual Composer). Retrying " +
            "will not help.",
         Actor.STYLEBI_ADMIN, "Enterprise Manager > Settings > Security > Actions",
         List.of(Map.of("kind", "stylebi_permission", "name", "Visual Composer",
                        "label", "Dashboard / Data Worksheet")),
         null);
   }

   /** The user lacks the Physical Table action that adding a database table to a worksheet needs. */
   public static WizPermissionDeniedException physicalTableDenied() {
      return new WizPermissionDeniedException(
         Code.PHYSICAL_TABLE_DENIED,
         Catalog.getCatalog().getString("composer.ws.boundPhysicalTableForbidden") +
            " Ask a StyleBI administrator to grant your role ACCESS on Physical Table in " +
            "Enterprise Manager (Settings > Security > Actions > Physical Table). Retrying " +
            "will not help.",
         Actor.STYLEBI_ADMIN, "Enterprise Manager > Settings > Security > Actions",
         List.of(Map.of("kind", "stylebi_permission", "name", "Physical Table",
                        "label", "Physical Table (ACCESS)")),
         null);
   }

   /** The user lacks the Free Form SQL action that a SQL query table needs. */
   public static WizPermissionDeniedException freeFormSqlDenied() {
      return new WizPermissionDeniedException(
         Code.FREE_FORM_SQL_DENIED,
         "You do not have the Free Form SQL permission this action needs. Ask a StyleBI " +
            "administrator to grant your role ACCESS on Free Form SQL in Enterprise Manager " +
            "(Settings > Security > Actions > Visual Composer > Free Form SQL). Retrying will " +
            "not help.",
         Actor.STYLEBI_ADMIN, "Enterprise Manager > Settings > Security > Actions",
         List.of(Map.of("kind", "stylebi_permission", "name", "Free Form SQL",
                        "label", "Free Form SQL (ACCESS)")),
         null);
   }

   /**
    * The repository refused {@code action} on {@code entry}. A conversation's working copy of
    * another user says nothing about the asset; any other entry is named by a display name, never
    * by an internal path or UUID.
    */
   public static WizPermissionDeniedException assetDenied(AssetPermissionException e) {
      AssetEntry entry = e.getEntry();
      String path = entry == null ? null : entry.getPath();

      if(path != null && (path.equals(WizUtil.SESSION_VISUALIZATION_FOLDER) ||
                          path.startsWith(WizUtil.SESSION_VISUALIZATION_FOLDER + "/") ||
                          path.equals(WizUtil.SESSION_WORKSHEET_FOLDER) ||
                          path.startsWith(WizUtil.SESSION_WORKSHEET_FOLDER + "/")))
      {
         return notYours();
      }

      ResourceAction action = e.getAction();
      boolean folder = entry != null && (entry.isFolder() || entry.isRepositoryFolder());
      String display = displayName(path);
      String verb;
      Code code;
      String need;

      if(action == ResourceAction.READ) {
         code = Code.ENTRY_READ_DENIED;
         verb = "open";
         need = "READ";
      }
      else if(action == ResourceAction.WRITE) {
         code = folder ? Code.FOLDER_WRITE_DENIED : Code.ENTRY_WRITE_DENIED;
         verb = folder ? "save into" : "modify";
         need = "WRITE";
      }
      else {
         code = Code.ENTRY_DELETE_DENIED;
         verb = "delete";
         need = "DELETE";
      }

      String message = "You do not have permission to " + verb + " \"" + display + "\". Ask a " +
         "StyleBI administrator to grant you " + need + " on it in Enterprise Manager " +
         "(Settings > Content > Repository > Security)" +
         (code == Code.FOLDER_WRITE_DENIED && !isRepositoryRoot(path) ?
            ", or choose another folder" : "") +
         ". Retrying will not help.";

      return new WizPermissionDeniedException(
         code, message, Actor.STYLEBI_ADMIN,
         "Enterprise Manager > Settings > Content > Repository > Security",
         List.of(Map.of("kind", "stylebi_permission", "name", need, "label", need + " on " + display)),
         Map.of("kind", folder ? "folder" : "entry", "displayName", display));
   }

   /**
    * The structured denial for {@code t} or one of its causes, or {@code null} when it is not a
    * denial this class can describe: a {@code WizPermissionDeniedException}, a repository
    * {@link AssetPermissionException}, or the Visual Composer action refusal. Other
    * {@code SecurityException}s keep their legacy answer.
    */
   public static WizPermissionDeniedException translate(Throwable t) {
      String composer = Catalog.getCatalog().getString("composer.authorization.permissionDenied");

      for(int depth = 0; t != null && depth < 8; depth++, t = t.getCause()) {
         if(t instanceof WizPermissionDeniedException w) {
            return w;
         }

         if(t instanceof AssetPermissionException a) {
            return assetDenied(a);
         }

         if((t instanceof java.lang.SecurityException ||
             t instanceof inetsoft.sree.security.SecurityException) &&
            composer != null && composer.equals(t.getMessage()))
         {
            return actionDenied();
         }
      }

      return null;
   }

   /** True for the repository root: a path of nothing but slashes. */
   private static boolean isRepositoryRoot(String path) {
      return path != null && !path.isEmpty() && path.chars().allMatch(c -> c == '/');
   }

   /**
    * What a person is shown for {@code path}: a wiz folder root by name, the rest of a path under
    * it as is, and any UUID segment (a conversation's working copy) replaced.
    */
   private static String displayName(String path) {
      if(path == null || path.isEmpty()) {
         return "this item";
      }

      int start = 0;

      while(start < path.length() && path.charAt(start) == '/') {
         start++;
      }

      if(start == path.length()) {
         return REPOSITORY_ROOT;
      }

      String shown = path;
      String components = "visualization-components-";
      String worksheets = "worksheet-components-";

      // a leading slash must not hide the root name, or its UUID would be shown
      String trimmed = path.substring(start);

      if(trimmed.startsWith(components) || trimmed.startsWith(worksheets)) {
         shown = trimmed;
         int slash = shown.indexOf('/');
         String root = shown.startsWith(components) ? "Visualization Components" :
            "Worksheet Components";
         shown = slash < 0 ? root : root + shown.substring(slash);
      }

      StringBuilder out = new StringBuilder();

      for(String segment : shown.split("/")) {
         if(out.length() > 0) {
            out.append('/');
         }

         out.append(UUID_SEGMENT.matcher(segment).matches() ? "(saved chart)" : segment);
      }

      return out.toString();
   }

   /**
    * The 403 answer for {@code t} when it is a denial this class describes, otherwise
    * {@code null}. For controllers whose own {@code catch(Exception)} would otherwise answer a
    * refusal as a generic failure.
    */
   public static org.springframework.http.ResponseEntity<Map<String, Object>> responseFor(
      Throwable t)
   {
      WizPermissionDeniedException denied = translate(t);
      return denied == null ? null : org.springframework.http.ResponseEntity.status(
         org.springframework.http.HttpStatus.FORBIDDEN).body(denied.toBody());
   }

   public Code getCode() {
      return code;
   }

   public Actor getActor() {
      return actor;
   }

   /**
    * The response body: {@code error}, {@code code}, {@code message}, {@code required},
    * {@code remediation} and, when set, {@code resource}. {@code errorMessage} repeats the message
    * for the callers that only read that field (the {@code /ws/generate} family).
    */
   public Map<String, Object> toBody() {
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("error", "permission_denied");
      body.put("code", code.name());
      body.put("message", getMessage());
      body.put("required", required);

      Map<String, Object> remediation = new LinkedHashMap<>();
      remediation.put("actor", actor.wire());

      if(where != null) {
         remediation.put("where", where);
      }

      remediation.put("retry", false);
      body.put("remediation", remediation);

      if(resource != null) {
         body.put("resource", resource);
      }

      body.put("errorMessage", getMessage());
      return body;
   }

   private static final String REPOSITORY_ROOT = "the repository root";
   private static final Pattern UUID_SEGMENT = Pattern.compile(
      "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
   private final Code code;
   private final Actor actor;
   private final String where;
   private final List<Map<String, String>> required;
   private final Map<String, String> resource;
}
