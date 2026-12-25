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

import inetsoft.report.LibManager;
import inetsoft.report.LibManagerProvider;
import inetsoft.sree.security.Permission;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.asset.AbstractAssetEngine;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetObject;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.DependencyHandler;
import inetsoft.uql.asset.sync.DependencyTransformer;
import inetsoft.util.audit.ActionRecord;
import inetsoft.web.admin.ai.scriptlibrary.ScriptLibraryAudit;
import inetsoft.web.admin.ai.scriptlibrary.ScriptLibraryValidator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.*;

/**
 * Wraps StyleBI's Script Library asset (LibManager, AssetEntry.Type.SCRIPT) -- a reusable script
 * function created once and callable from any viewsheet's script by name, independent of any
 * particular sheet -- under wiz's own JWT-authenticated, CSRF-exempt /api/wiz namespace (see
 * WizServiceAuthenticationFilter / CSRFFilter#isWizApi). Same shape DatasourceMetaApiController
 * already established for another repository-level, session-less asset.
 *
 * <p>Talks to LibManager directly rather than proxying OpenScriptController/ScriptController/
 * AssetTreeController/RemoveAssetController -- StyleBI's own internal Composer-SPA REST paths
 * (/api/composer/*, /api/script/*), which are session-cookie + CSRF protected and not reachable by
 * a stateless bearer-token client. Reusing the real service directly, not the internal controller,
 * is the same rule every other wiz agent controller already follows.
 *
 * <p>A script function is addressed by its plain name throughout -- LibManager's own key -- rather
 * than by an AssetEntry identifier round-tripped through an asset-tree lookup, which is what the
 * internal controllers do because they also render a tree UI. This surface has no tree to render.
 */
@RestController
@RequestMapping("/api/wiz/v1/script-library")
public class ScriptLibraryController {
   @Autowired
   public ScriptLibraryController(LibManagerProvider libManagerProvider,
                                  SecurityEngine securityEngine)
   {
      this(libManagerProvider, securityEngine,
           ScriptLibraryValidator.engineChecker()::check);
   }

   ScriptLibraryController(LibManagerProvider libManagerProvider, SecurityEngine securityEngine,
                           ScriptSyntaxChecker syntaxChecker)
   {
      this.libManagerProvider = libManagerProvider;
      this.securityEngine = securityEngine;
      this.syntaxChecker = syntaxChecker;
   }

   /**
    * Parse-only syntax check of a function text; throws when the text does not compile.
    */
   @FunctionalInterface
   interface ScriptSyntaxChecker extends ScriptLibraryValidator.SyntaxChecker {
   }

   /**
    * A failed syntax check. {@code cause} is the exception the checker threw, kept so a caller can
    * tell a syntax error from an unavailable engine.
    */
   record SyntaxError(String message, int line, int column, Exception cause) {}

   public record ScriptLibraryFunction(String name, String comment) {}

   /**
    * {@code resyncWarning} is non-null only on {@link #create}/{@link #update}/{@link #delete} --
    * {@link #read} leaves it null. A Script Library function is installed as a global JS binding
    * once, when a viewsheet session's script runtime (GraalJavaScriptEnv/Context) is first built;
    * nothing currently rebuilds that binding set for an already-open session when LibManager
    * changes (Redmine #76765 SSL-001). Until that staleness is fixed at the runtime level, the
    * mutating endpoints surface the caveat here so a caller doesn't have to discover it by getting
    * a stale/ReferenceError result from execute_script/run_script_live against a session that was
    * open before this call.
    */
   public record ScriptLibraryFunctionDetail(String name, String text, String comment,
                                              String resyncWarning) {}

   public record CreateScriptLibraryFunctionRequest(String name, String text, String comment) {}

   public record UpdateScriptLibraryFunctionRequest(String text, String comment) {}

   public record DeleteScriptLibraryFunctionResult(String resyncWarning) {}

   public record RenameScriptLibraryFunctionRequest(String newName) {}

   public record CheckScriptSyntaxResult(boolean ok, String message, Integer line, Integer column) {}

   public record CheckScriptSyntaxRequest(String script) {}

   private static final String RESYNC_WARNING =
      "Viewsheet sessions that were already open before this call may not see this change in " +
      "execute_script/run_script_live until they resync (e.g. via refresh_viewsheet) -- a " +
      "session's script runtime only picks up the current Script Library contents when it is " +
      "(re)built, not on every call.";

   @GetMapping
   public List<ScriptLibraryFunction> list(Principal principal) {
      LibManager lib = libManagerProvider.getManager(principal);
      List<ScriptLibraryFunction> out = new ArrayList<>();
      Enumeration<String> names = lib.getScripts();

      while(names.hasMoreElements()) {
         String name = names.nextElement();

         if(lib.isAuditScript(name) || !hasPermission(principal, name, ResourceAction.READ)) {
            continue;
         }

         out.add(new ScriptLibraryFunction(name, lib.getScriptComment(name)));
      }

      out.sort(Comparator.comparing(ScriptLibraryFunction::name));
      return out;
   }

   @GetMapping("/{name}")
   public ScriptLibraryFunctionDetail read(@PathVariable String name, Principal principal) {
      // Permission before existence throughout this controller: checking existence first lets a
      // caller with no permission on a name learn whether it exists from the error text.
      requirePermission(principal, name, ResourceAction.READ);
      LibManager lib = libManagerProvider.getManager(principal);
      requireExists(lib, name);
      return new ScriptLibraryFunctionDetail(name, lib.getScript(name), lib.getScriptComment(name), null);
   }

   @PostMapping
   public ScriptLibraryFunctionDetail create(@RequestBody CreateScriptLibraryFunctionRequest request,
                                             Principal principal) throws Exception
   {
      String name = request.name();

      if(name == null || name.isBlank()) {
         throw new IllegalArgumentException("create_script_library_function requires 'name'.");
      }

      if(request.text() == null || request.text().isBlank()) {
         throw new IllegalArgumentException("create_script_library_function requires 'text'.");
      }

      ActionRecord record = ScriptLibraryAudit.begin(
         principal, ActionRecord.ACTION_NAME_CREATE, ScriptLibraryAudit.functionObject(name));

      try {
         ScriptLibraryFunctionDetail result = doCreate(request, principal);
         ScriptLibraryAudit.succeed(record, "");
         return result;
      }
      catch(RefusedBeforeMutationException e) {
         // the UI's dialog refuses a duplicate name before saving and writes no record
         record = null;
         throw e;
      }
      catch(Exception e) {
         ScriptLibraryAudit.fail(record, e);
         throw e;
      }
      finally {
         ScriptLibraryAudit.write(record, principal);
      }
   }

   private ScriptLibraryFunctionDetail doCreate(CreateScriptLibraryFunctionRequest request,
                                                Principal principal) throws Exception
   {
      String name = request.name();
      requireValidName("name", name);
      requirePermission(principal, name, ResourceAction.WRITE);
      LibManager lib = libManagerProvider.getManager(principal);

      if(lib.getScript(name) != null) {
         throw new RefusedBeforeMutationException(
            "A script library function named '" + name + "' already exists. Use " +
            "update_script_library_function to change it, or pick a different name.");
      }

      requireCompiles(request.text());
      lib.setScript(name, request.text());
      DependencyHandler.getInstance().updateScriptDependencies(null, request.text(), scriptEntry(name));

      if(request.comment() != null && !request.comment().isBlank()) {
         lib.setScriptComment(name, request.comment());
      }

      lib.save();
      return new ScriptLibraryFunctionDetail(
         name, lib.getScript(name), lib.getScriptComment(name), RESYNC_WARNING);
   }

   @PutMapping("/{name}")
   public ScriptLibraryFunctionDetail update(@PathVariable String name,
                                             @RequestBody UpdateScriptLibraryFunctionRequest request,
                                             Principal principal) throws Exception
   {
      if(request.text() == null || request.text().isBlank()) {
         // permission and existence first, as before, so the arg check reveals nothing
         requirePermission(principal, name, ResourceAction.WRITE);
         requireExists(libManagerProvider.getManager(principal), name);
         throw new IllegalArgumentException("update_script_library_function requires 'text'.");
      }

      ActionRecord record = ScriptLibraryAudit.begin(
         principal, ActionRecord.ACTION_NAME_EDIT, ScriptLibraryAudit.functionObject(name));

      try {
         ScriptLibraryFunctionDetail result = doUpdate(name, request, principal);
         ScriptLibraryAudit.succeed(record, "");
         return result;
      }
      catch(Exception e) {
         ScriptLibraryAudit.fail(record, e);
         throw e;
      }
      finally {
         ScriptLibraryAudit.write(record, principal);
      }
   }

   private ScriptLibraryFunctionDetail doUpdate(String name,
                                                UpdateScriptLibraryFunctionRequest request,
                                                Principal principal) throws Exception
   {
      requirePermission(principal, name, ResourceAction.WRITE);
      LibManager lib = libManagerProvider.getManager(principal);
      requireExists(lib, name);

      String oldText = lib.getScript(name);
      String newText = request.text();
      // validate before any mutation so a refused update leaves the old text and dependency edges
      requireCompiles(newText);
      // Keeps the outgoing dependency graph in sync with the new body, the same way
      // OpenScriptController.saveScript does for a per-sheet script save -- otherwise delete()'s
      // dependency-safety check above is only as accurate as the last create/update wrote.
      DependencyHandler.getInstance().updateScriptDependencies(oldText, newText, scriptEntry(name));
      lib.setScript(name, newText);

      if(request.comment() != null) {
         lib.setScriptComment(name, request.comment());
      }

      lib.save();
      return new ScriptLibraryFunctionDetail(
         name, lib.getScript(name), lib.getScriptComment(name), RESYNC_WARNING);
   }

   /**
    * Renames a function. {@code LibManager.renameScript} relocates the registry key and renames the
    * function's own {@code function <oldName>(...)} declaration, so the new name is what
    * {@code GraalJavaScriptEngine.installLibraryFunctions} binds as the JS global.
    */
   @PostMapping("/{name}/rename")
   public ScriptLibraryFunctionDetail rename(@PathVariable String name,
                                             @RequestBody RenameScriptLibraryFunctionRequest request,
                                             Principal principal) throws Exception
   {
      String newName = request.newName();

      if(newName == null || newName.isBlank()) {
         throw new IllegalArgumentException("rename_script_library_function requires 'newName'.");
      }

      // named from the old name, before the rename runs
      ActionRecord record = ScriptLibraryAudit.begin(
         principal, ActionRecord.ACTION_NAME_RENAME, ScriptLibraryAudit.scriptObject(name));

      try {
         ScriptLibraryFunctionDetail result = doRename(name, newName, principal);
         ScriptLibraryAudit.succeed(
            record, "Target Entry: " + ScriptLibraryAudit.scriptObject(newName));
         return result;
      }
      catch(RefusedBeforeMutationException e) {
         // the UI returns a duplicate-name message before its audit try and writes no record
         record = null;
         throw e;
      }
      catch(Exception e) {
         ScriptLibraryAudit.fail(record, e);
         throw e;
      }
      finally {
         ScriptLibraryAudit.write(record, principal);
      }
   }

   private ScriptLibraryFunctionDetail doRename(String name, String newName, Principal principal)
      throws Exception
   {
      requireValidName("newName", newName);
      requirePermission(principal, name, ResourceAction.WRITE);
      requirePermission(principal, newName, ResourceAction.WRITE);
      LibManager lib = libManagerProvider.getManager(principal);
      requireExists(lib, name);

      if(lib.getScript(newName) != null) {
         throw new RefusedBeforeMutationException(
            "A script library function named '" + newName + "' already exists. Choose a " +
            "different name, or delete_script_library_function('" + newName + "') first.");
      }

      // Rename and save under the library monitor (the same one reloadLibrary()/save() use), so a
      // reload triggered by another thread cannot wipe the unsaved in-memory rename.
      synchronized(lib) {
         String newText = LibManager.renameFunctionDeclaration(name, newName, lib.getScript(name));
         // the rewritten declaration must still compile, or the renamed function would be stored
         // but never installed
         requireCompiles(newText);
         Permission permission = securityEngine.getPermission(ResourceType.SCRIPT, name);
         lib.renameScript(name, newName);
         lib.save();

         if(lib.getScript(name) != null || lib.getScript(newName) == null ||
            !Objects.equals(lib.getScript(newName), newText))
         {
            throw new IllegalStateException(
               "Renaming script library function '" + name + "' to '" + newName +
               "' did not take effect; the library was reloaded concurrently. Retry the rename.");
         }

         // Bug #80189: grants are keyed by name and outlive the script; move the grant with the
         // rename, or clear one stored at the target so the renamed function does not inherit it
         if(permission != null) {
            AbstractAssetEngine.movePermissionBestEffort(
               securityEngine, ResourceType.SCRIPT, name, newName, permission);
         }
         else {
            AbstractAssetEngine.removePermissionBestEffort(
               securityEngine, ResourceType.SCRIPT, newName);
         }

         return new ScriptLibraryFunctionDetail(
            newName, lib.getScript(newName), lib.getScriptComment(newName), RESYNC_WARNING);
      }
   }

   /**
    * {@code force=false} (the default) refuses a delete that would break another asset -- the
    * same dependency check {@code RemoveAssetController.checkScriptRemoveable} makes when the
    * human Composer's own delete dialog is not pre-confirmed. Skipping it (as the earlier
    * SPA-wrapping tool did by always sending {@code confirmed:true}) silently breaks whatever
    * referenced this function.
    */
   @DeleteMapping("/{name}")
   public DeleteScriptLibraryFunctionResult delete(
      @PathVariable String name,
      @RequestParam(required = false, defaultValue = "false") boolean force,
      Principal principal) throws Exception
   {
      ActionRecord record = ScriptLibraryAudit.begin(
         principal, ActionRecord.ACTION_NAME_DELETE, ScriptLibraryAudit.scriptObject(name));

      try {
         DeleteScriptLibraryFunctionResult result = doDelete(name, force, principal);
         ScriptLibraryAudit.succeed(record, "");
         return result;
      }
      catch(RefusedBeforeMutationException e) {
         // the UI shows only a confirm prompt here and writes no record
         record = null;
         throw e;
      }
      catch(Exception e) {
         ScriptLibraryAudit.fail(record, e);
         throw e;
      }
      finally {
         ScriptLibraryAudit.write(record, principal);
      }
   }

   /** A refusal the UI makes before auditing, so no record is written. */
   private static final class RefusedBeforeMutationException extends IllegalArgumentException {
      RefusedBeforeMutationException(String message) {
         super(message);
      }
   }

   private DeleteScriptLibraryFunctionResult doDelete(String name, boolean force,
                                                      Principal principal) throws Exception
   {
      requirePermission(principal, name, ResourceAction.DELETE);
      LibManager lib = libManagerProvider.getManager(principal);
      requireExists(lib, name);

      if(!force) {
         List<AssetObject> deps = DependencyTransformer.getDependencies(scriptEntry(name).toIdentifier());

         if(!deps.isEmpty()) {
            List<String> names = new ArrayList<>();

            for(AssetObject dep : deps) {
               names.add(dep instanceof AssetEntry entry ? entry.getDescription() : dep.toString());
            }

            throw new RefusedBeforeMutationException(
               "Script library function '" + name + "' is used by: " + String.join(", ", names) +
               ". Deleting it would break those. Pass force=true to delete anyway.");
         }
      }

      synchronized(lib) {
         // drop the function's edges to its callees so they are not refused as "used by" a deleted one
         DependencyHandler.getInstance().updateScriptDependencies(
            lib.getScript(name), null, scriptEntry(name));
         lib.removeScript(name);
         lib.save();

         if(lib.getScript(name) != null) {
            throw new IllegalStateException(
               "Deleting script library function '" + name + "' did not take effect; the " +
               "library was reloaded concurrently. Retry the delete.");
         }

         // Bug #80189: drop the SCRIPT grant with the script, as RemoveAssetController does
         AbstractAssetEngine.removePermissionBestEffort(securityEngine, ResourceType.SCRIPT, name);
      }

      return new DeleteScriptLibraryFunctionResult(RESYNC_WARNING);
   }

   @PostMapping("/check")
   public CheckScriptSyntaxResult checkSyntax(@RequestBody CheckScriptSyntaxRequest request) {
      SyntaxError error = diagnose(request.script());

      if(error != null) {
         return new CheckScriptSyntaxResult(false, error.message(), error.line(), error.column());
      }

      return new CheckScriptSyntaxResult(true, null, null, null);
   }

   /**
    * Runs the syntax check and unwraps a failure to its message and source location; null when the
    * text compiles. Shared by {@link #checkSyntax} and the save gate so both report identically.
    */
   SyntaxError diagnose(String text) {
      ScriptLibraryValidator.SyntaxError error =
         ScriptLibraryValidator.diagnose(syntaxChecker, text);
      return error == null ? null :
         new SyntaxError(error.message(), error.line(), error.column(), error.cause());
   }

   /**
    * Persistence gate for create/update/rename: the same parse-only check as
    * check_script_library_syntax and the native editor. It does not require the text to declare a
    * function named like the entry (var namespaces and IIFEs are valid entries). Top-level
    * let/const redeclarations are rejected here, which may be stricter than the installer's
    * let-to-var rewrite.
    */
   private void requireCompiles(String text) {
      try {
         ScriptLibraryValidator.requireCompiles(syntaxChecker, "text", text);
      }
      catch(ScriptLibraryValidator.EngineUnavailableException e) {
         // 503 through WizControllerErrorHandler's ResponseStatusException mapping; a bare
         // IllegalStateException would surface as a generic 500
         throw new ResponseStatusException(
            HttpStatus.SERVICE_UNAVAILABLE, e.getMessage(), e.getCause());
      }
   }

   private void requireValidName(String field, String name) {
      ScriptLibraryValidator.requireValidName(field, name);
   }

   private void requireExists(LibManager lib, String name) {
      if(lib.getScript(name) == null) {
         throw new IllegalArgumentException(
            "No script library function named '" + name + "'. list_script_library reports what " +
            "exists.");
      }
   }

   /**
    * COMPONENT_SCOPE, not GLOBAL_SCOPE -- confirmed against where script dependency records are
    * actually written and cleaned up: {@code LocalDependencyHandler.updateScriptDependencies} keys
    * a called function's dependents under COMPONENT_SCOPE, and {@code RemoveAssetController}'s own
    * post-delete cleanup deletes that same COMPONENT_SCOPE key for the script it just removed.
    * {@code RemoveAssetController.checkScriptRemoveable} itself looks these records up under
    * GLOBAL_SCOPE, which never matches and is a pre-existing bug in that method -- not a scope this
    * controller should copy, even though it was the original model for this method.
    */
   private AssetEntry scriptEntry(String name) {
      return new AssetEntry(AssetRepository.COMPONENT_SCOPE, AssetEntry.Type.SCRIPT, name, null);
   }

   private void requirePermission(Principal principal, String name, ResourceAction action) {
      if(!hasPermission(principal, name, action)) {
         throw new SecurityException(
            "No " + action + " permission on script library function '" + name + "'.");
      }
   }

   private boolean hasPermission(Principal principal, String name, ResourceAction action) {
      try {
         return securityEngine.checkPermission(principal, ResourceType.SCRIPT, name, action);
      }
      catch(Exception e) {
         return false;
      }
   }

   private final LibManagerProvider libManagerProvider;
   private final SecurityEngine securityEngine;
   private final ScriptSyntaxChecker syntaxChecker;
}
