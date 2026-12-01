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

import inetsoft.web.admin.schedule.model.ScheduleTaskEditorModel;
import inetsoft.web.viewsheet.service.LinkUri;
import inetsoft.web.wiz.service.WizScheduleOptionsService;
import inetsoft.web.wiz.service.WizScheduleService;
import inetsoft.web.wiz.service.WizScheduleService.FormatOptions;
import inetsoft.web.wiz.service.WizScheduleService.TaskRequest;
import inetsoft.web.wiz.service.WizScheduleService.TaskView;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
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
                                WizScheduleOptionsService optionsService)
   {
      this.service = service;
      this.optionsService = optionsService;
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
   public TaskView update(@PathVariable("name") String name, @RequestBody TaskRequest request,
                          Principal principal, @LinkUri String linkUri) throws Exception
   {
      return service.update(name, request, principal, linkUri);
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
                                  @RequestBody TaskRequest request, Principal principal,
                                  @LinkUri String linkUri) throws Exception
   {
      return service.validateUpdate(name, request, principal, linkUri);
   }

   /** The task the matching delete would remove; refuses what it would refuse, removes nothing. */
   @GetMapping(value = "/tasks/{name}/validate-delete",
               produces = MediaType.APPLICATION_JSON_VALUE)
   public TaskView validateDelete(@PathVariable("name") String name, Principal principal)
      throws Exception
   {
      return service.validateDelete(name, principal);
   }

   @DeleteMapping(value = "/tasks/{name}", produces = MediaType.APPLICATION_JSON_VALUE)
   public Map<String, Object> delete(@PathVariable("name") String name, Principal principal)
      throws Exception
   {
      service.delete(name, principal);
      return Map.of("deleted", true, "name", name);
   }

   /**
    * The Schedule tab's editor model of one of the caller's own tasks (Redmine #82615): every
    * condition, action and option, in the vocabulary the portal Schedule tab and the Enterprise
    * Manager save.
    */
   @GetMapping(value = "/tasks/{name}/editor", produces = MediaType.APPLICATION_JSON_VALUE)
   public ScheduleTaskEditorModel getEditorModel(@PathVariable("name") String name,
                                                 Principal principal)
      throws Exception
   {
      return service.getEditorModel(name, principal);
   }

   /** Saves the editor model over one of the caller's own tasks, as the Schedule tab does. */
   @PutMapping(value = "/tasks/{name}/editor", produces = MediaType.APPLICATION_JSON_VALUE)
   public TaskView saveEditorModel(@PathVariable("name") String name,
                                   @RequestBody ScheduleTaskEditorModel model,
                                   Principal principal, @LinkUri String linkUri)
      throws Exception
   {
      return service.saveEditorModel(name, null, model, true, principal, linkUri);
   }

   /** What the matching editor save would store; refuses what it would refuse, stores nothing. */
   @PutMapping(value = "/tasks/{name}/editor/validate",
               produces = MediaType.APPLICATION_JSON_VALUE)
   public TaskView validateEditorModel(@PathVariable("name") String name,
                                       @RequestBody ScheduleTaskEditorModel model,
                                       Principal principal, @LinkUri String linkUri)
      throws Exception
   {
      return service.saveEditorModel(name, null, model, false, principal, linkUri);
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

   private final WizScheduleService service;
   private final WizScheduleOptionsService optionsService;
}
