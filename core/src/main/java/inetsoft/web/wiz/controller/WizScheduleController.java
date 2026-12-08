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

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import inetsoft.util.MessageException;
import inetsoft.web.admin.schedule.model.ScheduleTaskEditorModel;
import inetsoft.web.security.auth.ResourceExistsException;
import inetsoft.web.viewsheet.service.LinkUri;
import inetsoft.web.wiz.WizPermissionDeniedException;
import inetsoft.web.wiz.service.WizScheduleFolders;
import inetsoft.web.wiz.service.WizScheduleOptionsService;
import inetsoft.web.wiz.service.WizScheduleService;
import inetsoft.web.wiz.service.WizScheduleService.FormatOptions;
import inetsoft.web.wiz.service.WizScheduleService.TaskRequest;
import inetsoft.web.wiz.service.WizScheduleService.TaskView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The dashboard schedule tasks of the signed-in user for the composer-chat plugin, with only the
 * login authorization (Redmine #82413, #82563). Not the admin task scope: see
 * {@link WizScheduleService} for how the Schedule permissions and task visibility are enforced on
 * the real user.
 */
@RestController
@RequestMapping("/api/wiz/v1/schedule")
public class WizScheduleController {
   public WizScheduleController(WizScheduleService service,
                                WizScheduleOptionsService optionsService,
                                WizScheduleFolders folders)
   {
      this.service = service;
      this.optionsService = optionsService;
      this.folders = folders;
   }

   @GetMapping(value = "/formats", produces = MediaType.APPLICATION_JSON_VALUE)
   public FormatOptions formats(Principal principal) {
      return service.getFormatOptions(principal);
   }

   /**
    * What the Schedule page's dropdowns and pickers offer the caller: the schedule options held,
    * time ranges, time zones, locales, formats, save locations, chainable tasks, Execute As
    * identities, task folders, recipients and, with a dashboard {@code path}, its bookmarks,
    * parameters, highlights and table assemblies. {@code include} (comma separated) limits it to
    * the named sections.
    */
   @GetMapping(value = "/options", produces = MediaType.APPLICATION_JSON_VALUE)
   public Map<String, Object> options(@RequestParam(value = "path", required = false) String path,
                                      @RequestParam(value = "scope", required = false) String scope,
                                      @RequestParam(value = "include", required = false)
                                         List<String> include,
                                      Principal principal) throws Exception
   {
      return optionsService.getOptions(path, scope, include, principal);
   }

   @GetMapping(value = "/tasks", produces = MediaType.APPLICATION_JSON_VALUE)
   public List<TaskView> list(@RequestParam(value = "path", required = false) String path,
                              @RequestParam(value = "scope", required = false) String scope,
                              @RequestParam(value = "folder", required = false) String folder,
                              @RequestParam(value = "owner", required = false) String owner,
                              Principal principal) throws Exception
   {
      return service.list(path, scope, folder, owner, principal);
   }

   @GetMapping(value = "/tasks/{name}", produces = MediaType.APPLICATION_JSON_VALUE)
   public TaskView get(@PathVariable("name") String name,
                       @RequestParam(value = "owner", required = false) String owner,
                       Principal principal)
   {
      return service.get(name, owner, principal);
   }

   @PostMapping(value = "/tasks", produces = MediaType.APPLICATION_JSON_VALUE)
   public TaskView create(@RequestBody TaskRequest request, Principal principal,
                          @LinkUri String linkUri) throws Exception
   {
      return service.create(request, principal, linkUri);
   }

   @PutMapping(value = "/tasks/{name}", produces = MediaType.APPLICATION_JSON_VALUE)
   public TaskView update(@PathVariable("name") String name,
                          @RequestParam(value = "owner", required = false) String owner,
                          @RequestBody TaskRequest request,
                          Principal principal, @LinkUri String linkUri) throws Exception
   {
      return service.update(name, owner, request, principal, linkUri);
   }

   /** What the matching create would store; refuses what it would refuse, stores nothing. */
   @PostMapping(value = "/tasks/validate", produces = MediaType.APPLICATION_JSON_VALUE)
   public TaskView validateCreate(@RequestBody TaskRequest request, Principal principal,
                                  @LinkUri String linkUri) throws Exception
   {
      return service.validateCreate(request, principal, linkUri);
   }

   /** What the matching update would store; refuses what it would refuse, stores nothing. */
   @PutMapping(value = "/tasks/{name}/validate", produces = MediaType.APPLICATION_JSON_VALUE)
   public TaskView validateUpdate(@PathVariable("name") String name,
                                  @RequestParam(value = "owner", required = false) String owner,
                                  @RequestBody TaskRequest request, Principal principal,
                                  @LinkUri String linkUri) throws Exception
   {
      return service.validateUpdate(name, owner, request, principal, linkUri);
   }

   /** The task the matching delete would remove; refuses what it would refuse, removes nothing. */
   @GetMapping(value = "/tasks/{name}/validate-delete",
               produces = MediaType.APPLICATION_JSON_VALUE)
   public TaskView validateDelete(@PathVariable("name") String name,
                                  @RequestParam(value = "owner", required = false) String owner,
                                  Principal principal)
      throws Exception
   {
      return service.validateDelete(name, owner, principal);
   }

   @DeleteMapping(value = "/tasks/{name}", produces = MediaType.APPLICATION_JSON_VALUE)
   public Map<String, Object> delete(@PathVariable("name") String name,
                                     @RequestParam(value = "owner", required = false) String owner,
                                     Principal principal)
      throws Exception
   {
      service.delete(name, owner, principal);
      return Map.of("deleted", true, "name", name);
   }

   /**
    * The tasks the matching delete of several of the caller's own tasks would remove; refuses
    * what it would refuse (naming the task), removes nothing.
    */
   @PostMapping(value = "/tasks/delete/validate", produces = MediaType.APPLICATION_JSON_VALUE)
   public List<TaskView> validateDeleteTasks(@RequestBody DeleteTasksRequest request,
                                             Principal principal)
      throws Exception
   {
      return service.validateDeleteTasks(request == null ? null : request.names(),
                                         request == null ? null : request.tasks(), principal);
   }

   /** Deletes several of the caller's own tasks, all or none. */
   @PostMapping(value = "/tasks/delete", produces = MediaType.APPLICATION_JSON_VALUE)
   public Map<String, Object> deleteTasks(@RequestBody DeleteTasksRequest request,
                                          Principal principal)
      throws Exception
   {
      List<String> deleted = service.deleteTasks(request == null ? null : request.names(),
                                                 request == null ? null : request.tasks(),
                                                 principal);
      return Map.of("deleted", true, "names", deleted);
   }

   /**
    * The task "Run Now" would start; refuses what "Run Now" refuses (a task the caller cannot see,
    * a scheduler that is not started, a disabled task), starts nothing.
    */
   @PostMapping(value = "/tasks/{name}/run/validate", produces = MediaType.APPLICATION_JSON_VALUE)
   public TaskView validateRun(@PathVariable("name") String name,
                               @RequestParam(value = "owner", required = false) String owner,
                               Principal principal)
      throws Exception
   {
      return service.validateRun(name, owner, principal);
   }

   /** Asks the Scheduler to run the task now, as the Schedule page's "Run Now" does. */
   @PostMapping(value = "/tasks/{name}/run", produces = MediaType.APPLICATION_JSON_VALUE)
   public WizScheduleService.RunResult run(
      @PathVariable("name") String name,
      @RequestParam(value = "owner", required = false) String owner, Principal principal)
      throws Exception
   {
      return service.run(name, owner, principal);
   }

   /** Asks the Scheduler to cancel the task's current run, as the page's "Stop Now" does. */
   @PostMapping(value = "/tasks/{name}/stop", produces = MediaType.APPLICATION_JSON_VALUE)
   public WizScheduleService.RunResult stop(
      @PathVariable("name") String name,
      @RequestParam(value = "owner", required = false) String owner, Principal principal)
      throws Exception
   {
      return service.stop(name, owner, principal);
   }

   /**
    * What the matching folder operation (create, rename, move, delete) would do; refuses what it
    * would refuse, changes nothing.
    */
   @PostMapping(value = "/folders/validate", produces = MediaType.APPLICATION_JSON_VALUE)
   public WizScheduleFolders.FolderResult validateFolders(
      @RequestBody WizScheduleFolders.FolderRequest request, Principal principal)
      throws Exception
   {
      return folders.validate(request, principal);
   }

   /** A task folder operation of the Schedule page: create, rename, move, delete. */
   @PostMapping(value = "/folders", produces = MediaType.APPLICATION_JSON_VALUE)
   public WizScheduleFolders.FolderResult changeFolders(
      @RequestBody WizScheduleFolders.FolderRequest request, Principal principal)
      throws Exception
   {
      return folders.apply(request, principal);
   }

   /**
    * The tasks to delete together: {@code names} for the caller's own tasks, or {@code tasks}
    * ({name, owner} each) when any is a task of another owner (Bug #83320); not both.
    */
   @JsonIgnoreProperties(ignoreUnknown = false)
   public record DeleteTasksRequest(List<String> names, List<WizScheduleService.TaskRef> tasks) {
   }

   /**
    * The Schedule tab's editor model of one of the caller's own tasks (Redmine #82615): every
    * condition, action and option, in the vocabulary the portal Schedule tab and the Enterprise
    * Manager save.
    */
   @GetMapping(value = "/tasks/{name}/editor", produces = MediaType.APPLICATION_JSON_VALUE)
   public ScheduleTaskEditorModel getEditorModel(@PathVariable("name") String name,
                                                 @RequestParam(value = "owner", required = false)
                                                 String owner,
                                                 Principal principal)
      throws Exception
   {
      return service.getEditorModel(name, owner, principal);
   }

   /** Saves the editor model over one of the caller's own tasks, as the Schedule tab does. */
   @PutMapping(value = "/tasks/{name}/editor", produces = MediaType.APPLICATION_JSON_VALUE)
   public TaskView saveEditorModel(@PathVariable("name") String name,
                                   @RequestParam(value = "owner", required = false) String owner,
                                   @RequestBody ScheduleTaskEditorModel model,
                                   Principal principal, @LinkUri String linkUri)
      throws Exception
   {
      return service.saveEditorModel(name, owner, null, model, true, principal, linkUri);
   }

   /** What the matching editor save would store; refuses what it would refuse, stores nothing. */
   @PutMapping(value = "/tasks/{name}/editor/validate",
               produces = MediaType.APPLICATION_JSON_VALUE)
   public TaskView validateEditorModel(@PathVariable("name") String name,
                                       @RequestParam(value = "owner", required = false)
                                       String owner,
                                       @RequestBody ScheduleTaskEditorModel model,
                                       Principal principal, @LinkUri String linkUri)
      throws Exception
   {
      return service.saveEditorModel(name, owner, null, model, false, principal, linkUri);
   }

   /** Creates a task of the caller from an editor model, in a task folder they can read. */
   @PostMapping(value = "/editor", produces = MediaType.APPLICATION_JSON_VALUE)
   public TaskView createFromEditorModel(@RequestBody ScheduleTaskEditorModel model,
                                         @RequestParam(value = "folder", required = false)
                                         String folder,
                                         Principal principal, @LinkUri String linkUri)
      throws Exception
   {
      return service.saveEditorModel(null, folder, model, true, principal, linkUri);
   }

   /** What the matching editor create would store; refuses what it would refuse, stores nothing. */
   @PostMapping(value = "/editor/validate", produces = MediaType.APPLICATION_JSON_VALUE)
   public TaskView validateCreateFromEditorModel(@RequestBody ScheduleTaskEditorModel model,
                                                 @RequestParam(value = "folder",
                                                               required = false)
                                                 String folder,
                                                 Principal principal, @LinkUri String linkUri)
      throws Exception
   {
      return service.saveEditorModel(null, folder, model, false, principal, linkUri);
   }

   /**
    * A name the Schedule tab refuses because a task of that name exists (Bug #82615): 409 with
    * the tab's own message. The shared save throws it, and the wiz advice had no mapping for it,
    * so the caller was told it hit a server bug.
    */
   @ExceptionHandler(ResourceExistsException.class)
   public ResponseEntity<Map<String, String>> handleExists(ResourceExistsException e) {
      LOG.warn("Schedule task refused, name exists: {}", e.getMessage());
      return error(HttpStatus.CONFLICT, e.getMessage());
   }

   /**
    * The repository refused a read or write on an entry the task works with, for example the
    * dashboard of an action. It is a {@code MessageException}, which the handler below answers as
    * a 400, so it is answered here, as the same unified 403 the other wiz endpoints return.
    */
   @ExceptionHandler(inetsoft.uql.asset.AssetPermissionException.class)
   public ResponseEntity<Map<String, Object>> handleAssetDenied(
      inetsoft.uql.asset.AssetPermissionException e)
   {
      WizPermissionDeniedException denied = WizPermissionDeniedException.assetDenied(e);
      LOG.warn("Schedule request refused by the repository ({}, {})", denied.getCode(),
               e.getAction());
      return new ResponseEntity<>(denied.toBody(), HttpStatus.FORBIDDEN);
   }

   /**
    * A task the Schedule tab refuses to save (a time out of range, content only a site
    * administrator may change, ...): 400 with the tab's own message, the message the Enterprise
    * Manager, the portal and the admin plugin show for the same input.
    */
   @ExceptionHandler(MessageException.class)
   public ResponseEntity<Map<String, String>> handleRefused(MessageException e) {
      LOG.warn("Schedule task refused: {}", e.getMessage());
      return error(HttpStatus.BAD_REQUEST, e.getMessage());
   }

   /**
    * A schedule permission refusal: 403 that says what was refused. The wiz advice answers every
    * security exception with one generic text, which here hid the reason (no Schedule permission,
    * a task folder, an option the user may not set, a task or owner that is not the caller's).
    * The schedule services name the caller in their "Unauthorized ... by &lt;principal&gt;"
    * messages, and the principal's text carries the client host, roles and groups, so every such
    * message is cut down to what was refused (see {@link #forbiddenMessage(String)}).
    */
   @ExceptionHandler({ inetsoft.sree.security.SecurityException.class,
                       java.lang.SecurityException.class })
   public ResponseEntity<Map<String, String>> handleForbidden(Exception e) {
      LOG.warn("Schedule request refused: {}", e.getMessage());
      return error(HttpStatus.FORBIDDEN, forbiddenMessage(e.getMessage()));
   }

   /**
    * The refusal text a client may see. The schedule services word every refusal of a named
    * resource as {@code Unauthorized <what> "<name>" by <caller>[, <reason>]}, where the caller is
    * a principal's text (user, client host, roles, groups, organization) or "user &lt;name&gt;".
    * The caller part is removed and what was refused, the name and the reason are kept; a task
    * the caller may not touch gets the plainer "your own schedule tasks" wording. A message that
    * still names a principal after that is replaced by a generic refusal.
    */
   static String forbiddenMessage(String message) {
      if(message == null || message.isBlank()) {
         return GENERIC_FORBIDDEN;
      }

      Matcher matcher = UNAUTHORIZED_BY.matcher(message.trim());

      if(matcher.matches()) {
         String what = matcher.group(1);
         String name = matcher.group(2);
         String reason = matcher.group(4);

         if("access to resource".equals(what) && matcher.group(3) == null) {
            return "You can only read and change your own schedule tasks: \"" + name +
               "\" is not one of them, or the request names another owner or another " +
               "organization.";
         }

         return "Unauthorized " + what + " \"" + name + "\"" +
            (reason == null ? "" : reason) + ".";
      }

      return message.contains("Principal[") ? GENERIC_FORBIDDEN : message;
   }

   private static ResponseEntity<Map<String, String>> error(HttpStatus status, String message) {
      return new ResponseEntity<>(Map.of("error", message == null || message.isBlank() ?
         status.getReasonPhrase() : message), status);
   }

   private static final String GENERIC_FORBIDDEN =
      "You do not have permission to do this with the schedule task.";
   // "Unauthorized <what> "<name>" by [user ]<caller>[, <reason>][.]": group 1 what was refused,
   // 2 the name, 3 "user " for the folder forms, 4 the reason the services append after the
   // caller (an owner that would shadow a site admin, the owner a task would run as)
   private static final Pattern UNAUTHORIZED_BY = Pattern.compile(
      "Unauthorized ([^\"]+?) \"(.*?)\" by (user )?.*?" +
      "(, (?:the owner doesn't exist and has the name of a site admin" +
      "|the task would run as its owner \"[^\"]*\"" +
      "|it isn't readable by the user or the task's run principal \\S+))?\\.?",
      Pattern.DOTALL);
   private static final Logger LOG = LoggerFactory.getLogger(WizScheduleController.class);
   private final WizScheduleService service;
   private final WizScheduleOptionsService optionsService;
   private final WizScheduleFolders folders;
}
