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
package inetsoft.web.wiz.service;

import inetsoft.report.internal.Util;
import inetsoft.report.io.csv.CSVConfig;
import inetsoft.sree.schedule.ScheduleAlert;
import inetsoft.sree.schedule.ServerPathInfo;
import inetsoft.sree.schedule.ViewsheetAction;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.util.Tool;
import inetsoft.web.admin.schedule.ScheduleService;
import inetsoft.web.admin.schedule.model.ServerLocation;
import inetsoft.web.admin.schedule.model.ServerPathInfoModel;
import inetsoft.web.portal.model.CSVConfigModel;
import inetsoft.web.wiz.service.WizScheduleOptionsService.DashboardLists;
import inetsoft.web.wiz.service.WizScheduleOptionsService.HighlightView;
import inetsoft.web.wiz.service.WizScheduleService.AlertSpec;
import inetsoft.web.wiz.service.WizScheduleService.HighlightSpec;
import inetsoft.web.wiz.service.WizScheduleService.NotificationSpec;
import inetsoft.web.wiz.service.WizScheduleService.SaveCsvSpec;
import inetsoft.web.wiz.service.WizScheduleService.SaveFileSpec;
import inetsoft.web.wiz.service.WizScheduleService.SaveToDiskSpec;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The pure parts of the Save to Disk, Notification of Task Status and Alert sections of a
 * dashboard action of a schedule task request: what each section becomes (the Schedule tab's
 * model of the files and the action's fields), the shape a read gives it in, and the comparison
 * the check that the Schedule tab's save kept what was asked is made of.
 *
 * <p>Each rule is the Schedule page's own. A file is saved to a server location (a label and a
 * path inside it) when the server has locations, as the page requires, and to any path
 * otherwise; an FTP or SFTP path logs in with the user name and password (or a secret id where
 * the server offers secrets) typed for it; a CSV file needs the tables it exports; an alert names
 * highlights the dashboard has. A password is never read back, only a placeholder that stands
 * for the stored one.</p>
 */
final class WizScheduleDelivery {
   private WizScheduleDelivery() {
   }

   /** The save formats of a dashboard, by the name the Schedule page offers them under. */
   private static final Map<String, Integer> SAVE_TYPES = new LinkedHashMap<>();

   static {
      SAVE_TYPES.put(FileFormatInfo.EXPORT_NAME_EXCEL, FileFormatInfo.EXPORT_TYPE_EXCEL);
      SAVE_TYPES.put(FileFormatInfo.EXPORT_NAME_POWERPOINT, FileFormatInfo.EXPORT_TYPE_POWERPOINT);
      SAVE_TYPES.put(FileFormatInfo.EXPORT_NAME_PDF, FileFormatInfo.EXPORT_TYPE_PDF);
      SAVE_TYPES.put(FileFormatInfo.EXPORT_NAME_HTML, FileFormatInfo.EXPORT_TYPE_HTML);
      SAVE_TYPES.put(FileFormatInfo.EXPORT_NAME_PNG, FileFormatInfo.EXPORT_TYPE_PNG);
      SAVE_TYPES.put(FileFormatInfo.EXPORT_NAME_CSV, FileFormatInfo.EXPORT_TYPE_CSV);
   }

   /** The name of a save format type, null for a type the Schedule page does not offer. */
   static String formatName(int type) {
      for(Map.Entry<String, Integer> entry : SAVE_TYPES.entrySet()) {
         if(entry.getValue() == type) {
            return entry.getKey();
         }
      }

      return null;
   }

   /**
    * The names the dashboard lists, read once and only when something named needs checking; a
    * dashboard that cannot be read refuses the name instead of storing it unchecked.
    */
   static final class Lists {
      Lists(Source source) {
         this.source = source;
      }

      @FunctionalInterface
      interface Source {
         DashboardLists read() throws Exception;
      }

      DashboardLists get(String field) {
         if(lists == null) {
            try {
               lists = source.read();
            }
            catch(Exception e) {
               throw new IllegalArgumentException(
                  "'" + field + "' cannot be checked: the dashboard's highlights and tables could " +
                  "not be read (" + e.getMessage() + ").", e);
            }
         }

         return lists;
      }

      private final Source source;
      private DashboardLists lists;
   }

   // Save to Disk

   /**
    * The files a Save to Disk entry saves: for each, the format and the Schedule tab's model of
    * where it goes, in the order the request gave them, and the path info the stored action holds
    * for it once saved.
    */
   record SaveFiles(List<Integer> formats, List<ServerPathInfoModel> models,
                    List<ServerPathInfo> infos)
   {
   }

   /**
    * @param files     the entries of the request, in the request's order.
    * @param action    the index of the action, for a refusal.
    * @param stored    the stored action this one replaces, or null.
    * @param locations the server locations the Save to Disk action offers.
    * @param offered   the names of the save formats the server offers.
    * @param secrets   whether the server stores secrets (a secret id can be given).
    */
   static SaveFiles files(List<SaveFileSpec> files, int action, ViewsheetAction stored,
                          List<ServerLocation> locations, List<String> offered, boolean secrets)
   {
      List<Integer> formats = new ArrayList<>();
      List<ServerPathInfoModel> models = new ArrayList<>();
      List<ServerPathInfo> infos = new ArrayList<>();
      Set<Integer> seen = new LinkedHashSet<>();

      for(int j = 0; files != null && j < files.size(); j++) {
         SaveFileSpec spec = files.get(j);
         String prefix = WizScheduleActions.field(action, "saveToDisk.files[" + j + "]");

         if(spec == null) {
            throw new IllegalArgumentException(
               "'" + prefix + "' must be an object with a format and a path.");
         }

         int type = format(spec.format(), offered, prefix + ".format");

         if(!seen.add(type)) {
            throw new IllegalArgumentException(
               "'" + prefix + ".format' " + formatName(type) + " is given twice; a format is " +
               "saved to one file (change the path of the first entry).");
         }

         ServerPathInfo storedInfo = stored == null ? null : stored.getFilePathInfo(type);
         ServerPathInfoModel model = locations.isEmpty() ?
            freePath(spec, prefix, storedInfo, type, secrets) :
            locationPath(spec, prefix, storedInfo, type, locations);
         formats.add(type);
         models.add(model);
         infos.add(info(model));
      }

      return new SaveFiles(formats, models, infos);
   }

   /**
    * The files a stored action already saves, for an entry that changes only the layout of the
    * saved files; {@code models} is null: the editor model already holds them.
    */
   static SaveFiles storedFiles(ViewsheetAction stored) {
      List<Integer> formats = new ArrayList<>();

      for(int format : stored.getSaveFormats()) {
         formats.add(format);
      }

      formats.sort(null);
      List<ServerPathInfo> infos = new ArrayList<>();

      for(int format : formats) {
         infos.add(stored.getFilePathInfo(format));
      }

      return new SaveFiles(formats, null, infos);
   }

   /**
    * Whether the Save to Disk section the request asks for is the one the stored action already
    * has: a user without the option may send back what the action holds, nothing else.
    */
   static boolean sameSaved(SaveFiles files, ViewsheetAction want, ViewsheetAction stored) {
      Map<Integer, ServerPathInfo> wanted = new LinkedHashMap<>();

      for(int j = 0; j < files.formats().size(); j++) {
         wanted.put(files.formats().get(j), files.infos().get(j));
      }

      if(stored == null) {
         return wanted.isEmpty();
      }

      return fileSignatures(wanted).equals(fileSignatures(stored.getFilePathsMap())) &&
         (wanted.isEmpty() ||
            want.isSaveToServerMatch() == stored.isSaveToServerMatch() &&
            want.isSaveToServerExpandSelections() == stored.isSaveToServerExpandSelections() &&
            want.isSaveToServerOnlyDataComponents() == stored.isSaveToServerOnlyDataComponents() &&
            want.isSaveExportAllTabbedTables() == stored.isSaveExportAllTabbedTables() &&
            csvSignature(want.getSaveCSVConfig()).equals(csvSignature(stored.getSaveCSVConfig())));
   }

   /** Whether the notification the action now has is the one the stored action already has. */
   static boolean sameNotification(ViewsheetAction want, ViewsheetAction stored) {
      List<String> wantTo = WizScheduleService.split(want.getNotifications());
      List<String> storedTo = stored == null ? List.of() :
         WizScheduleService.split(stored.getNotifications());
      return wantTo.equals(storedTo) &&
         (wantTo.isEmpty() || stored != null && want.isNotifyError() == stored.isNotifyError() &&
            want.isLink() == stored.isLink());
   }

   /** The Schedule page's name for a format of the request, any case. */
   private static int format(String requested, List<String> offered, String field) {
      if(requested == null || requested.isBlank()) {
         throw new IllegalArgumentException(
            "'" + field + "' is required; use one of " + String.join(", ", offered) + ".");
      }

      for(String name : offered) {
         if(name.equalsIgnoreCase(requested.trim()) && SAVE_TYPES.containsKey(name)) {
            return SAVE_TYPES.get(name);
         }
      }

      throw new IllegalArgumentException(
         "'" + field + "' \"" + requested + "\" is not a format Save to Disk offers; use one of " +
         String.join(", ", offered) + ".");
   }

   /** A file in a server location: the location's label and a path inside its folder. */
   private static ServerPathInfoModel locationPath(SaveFileSpec spec, String prefix,
                                                   ServerPathInfo storedInfo, int type,
                                                   List<ServerLocation> locations)
   {
      boolean noLocation = spec.location() == null || spec.location().isBlank();
      boolean noPath = spec.path() == null || spec.path().isBlank();

      // a stored file outside every location is kept as it is stored, with its own login, so the
      // read of a task made before the locations were configured can be sent back
      if(noLocation && !noPath && storedInfo != null &&
         Objects.equals(storedInfo.getPath(), spec.path().trim()))
      {
         requireStoredLogin(spec, prefix, storedInfo);
         return ServerPathInfoModel.builder().from(storedInfo).oldFormat(type).build();
      }

      if(noLocation) {
         throw new IllegalArgumentException(
            "'" + prefix + ".location' is required: this server saves files to one of its " +
            "server locations (" + labels(locations) + "); the location's own login is used, " +
            "so a login is not given.");
      }

      requireNoLogin(spec, prefix, "the server location's own login is used");

      if(noPath) {
         throw new IllegalArgumentException(
            "'" + prefix + ".path' is required: the file's path inside the location.");
      }

      ServerLocation location = location(spec.location().trim(), locations, prefix + ".location");
      String relative = relative(spec.path(), prefix + ".path");
      String full = location.path() + "/" + relative;
      requireValidPath(full, prefix + ".path");
      return ServerPathInfoModel.builder()
         .from((ServerPathInfoModel) location.pathInfoModel())
         .path(full)
         .oldFormat(storedInfo == null ? -1 : type)
         .build();
   }

   /** A file on a server without server locations: the whole path and, for FTP, the login. */
   private static ServerPathInfoModel freePath(SaveFileSpec spec, String prefix,
                                               ServerPathInfo storedInfo, int type,
                                               boolean secrets)
   {
      if(spec.location() != null && !spec.location().isBlank()) {
         throw new IllegalArgumentException(
            "'" + prefix + ".location' \"" + spec.location() + "\" is not a server location: " +
            "this server has none; give the whole file path in 'path'.");
      }

      if(spec.path() == null || spec.path().isBlank()) {
         throw new IllegalArgumentException("'" + prefix + ".path' is required.");
      }

      String path = spec.path().trim();
      requireValidPath(path, prefix + ".path");
      String lower = path.toLowerCase(Locale.ROOT);
      boolean ftp = lower.startsWith("ftp://") || lower.startsWith("sftp://");
      boolean secret = spec.secretId() != null && !spec.secretId().isBlank();
      boolean password = spec.password() != null;

      if(!ftp) {
         requireNoLogin(spec, prefix, "a login applies only to an ftp:// or sftp:// path");
      }

      if(secret && !secrets) {
         throw new IllegalArgumentException(
            "'" + prefix + ".secretId' is not available: this server does not store secrets; " +
            "give 'username' and 'password'.");
      }

      if(secret && (password || spec.username() != null && !spec.username().isBlank())) {
         throw new IllegalArgumentException(
            "'" + prefix + ".secretId' and the 'username' and 'password' are both given; use " +
            "one.");
      }

      if(password && Util.PLACEHOLDER_PASSWORD.equals(spec.password()) &&
         (storedInfo == null || storedInfo.isUseCredential() ||
            storedInfo.getPassword() == null || storedInfo.getPassword().isEmpty()))
      {
         throw new IllegalArgumentException(
            "'" + prefix + ".password' is the placeholder a read gives for a stored password, " +
            "but this file has none to keep; give the password itself.");
      }

      // the save keeps a stored password only for the server and the user it was stored for
      if(password && Util.PLACEHOLDER_PASSWORD.equals(spec.password()) && storedInfo != null &&
         !ScheduleService.isSameLogin(path, spec.username(), storedInfo.getPath(),
                                      storedInfo.getUsername()))
      {
         throw new IllegalArgumentException(
            "'" + prefix + ".password' is the placeholder a read gives for the password stored " +
            "for " + storedInfo.getPath() + (Tool.isEmptyString(storedInfo.getUsername()) ? "" :
               " (user " + storedInfo.getUsername() + ")") + ", which is not kept for another " +
            "server or user; give the password itself.");
      }

      ServerPathInfoModel.Builder model = ServerPathInfoModel.builder()
         .path(path)
         .ftp(ftp)
         .useCredential(secret)
         .oldFormat(storedInfo == null ? -1 : type);

      if(secret) {
         model.secretId(spec.secretId().trim());
      }
      else if(ftp) {
         model.username(spec.username() == null || spec.username().isBlank() ? null :
                           spec.username().trim());
         model.password(spec.password());
      }

      return model.build();
   }

   private static void requireNoLogin(SaveFileSpec spec, String prefix, String why) {
      String given = spec.username() != null && !spec.username().isBlank() ? "username" :
         spec.password() != null ? "password" :
         spec.secretId() != null && !spec.secretId().isBlank() ? "secretId" : null;

      if(given != null) {
         throw new IllegalArgumentException(
            "'" + prefix + "." + given + "' is not used for this file: " + why + ".");
      }
   }

   /**
    * A stored file outside every server location is kept only as it is stored: the login a read
    * shows for it (the user, the placeholder for a stored password, or the secret id) may be sent
    * back, nothing else; to change it the file is moved into a server location.
    */
   private static void requireStoredLogin(SaveFileSpec spec, String prefix,
                                          ServerPathInfo stored)
   {
      String hint = "a file outside every server location is kept only as it is stored; give " +
         "'location' and a path inside it to change it";
      boolean user = spec.username() != null && !spec.username().isBlank();
      boolean secret = spec.secretId() != null && !spec.secretId().isBlank();

      if(user && (stored.isUseCredential() ||
                  !spec.username().trim().equals(Tool.defaultIfNull(stored.getUsername(), ""))))
      {
         throw new IllegalArgumentException(
            "'" + prefix + ".username' differs from the login stored for this file: " + hint +
            ".");
      }

      if(spec.password() != null &&
         !(Util.PLACEHOLDER_PASSWORD.equals(spec.password()) && !stored.isUseCredential() &&
            !Tool.isEmptyString(stored.getPassword())))
      {
         throw new IllegalArgumentException(
            "'" + prefix + ".password' differs from the password stored for this file (send back " +
            "the placeholder a read gives to keep it): " + hint + ".");
      }

      if(secret && !(stored.isUseCredential() && spec.secretId().trim().equals(stored.getSecretId())))
      {
         throw new IllegalArgumentException(
            "'" + prefix + ".secretId' differs from the secret id stored for this file: " + hint +
            ".");
      }
   }

   /**
    * The server location a label names, exactly or else in any case; a label two locations share
    * is refused rather than guessed.
    */
   private static ServerLocation location(String label, List<ServerLocation> locations,
                                          String field)
   {
      List<ServerLocation> found = locations.stream()
         .filter(l -> l.label().equals(label)).toList();

      if(found.isEmpty()) {
         found = locations.stream().filter(l -> l.label().equalsIgnoreCase(label)).toList();
      }

      if(found.isEmpty()) {
         throw new IllegalArgumentException(
            "'" + field + "' \"" + label + "\" is not a server location; use one of " +
            labels(locations) + ".");
      }

      if(found.size() > 1) {
         throw new IllegalArgumentException(
            "'" + field + "' \"" + label + "\" names " + found.size() + " server locations; " +
            "the server's schedule settings must give each location its own label before a file " +
            "can be saved to one of them.");
      }

      return found.get(0);
   }

   private static String labels(List<ServerLocation> locations) {
      return String.join(", ", locations.stream().map(l -> "\"" + l.label() + "\"").toList());
   }

   /**
    * The path inside a location, written as the Schedule page's own field takes it: relative to
    * the location's folder, with no way out of it. A leading slash or drive, a ':' (a drive or a
    * file stream), a part that is a parent reference however the file system spells it ('..',
    * '...', '.. '), a part that ends in a dot or a space (Windows drops them) and a control
    * character are refused.
    */
   private static String relative(String path, String field) {
      String clean = path.trim();

      if(clean.matches("^([/\\\\]|[a-zA-Z]:).*")) {
         throw new IllegalArgumentException(
            "'" + field + "' \"" + path + "\" is not inside the server location: give the path " +
            "relative to the location's folder, without a leading slash or a drive.");
      }

      if(clean.indexOf(':') >= 0 || clean.chars().anyMatch(c -> c < 0x20)) {
         throw new IllegalArgumentException(
            "'" + field + "' \"" + path + "\" contains a character a path inside a location may " +
            "not have (':' or a control character).");
      }

      for(String part : clean.split("[/\\\\]", -1)) {
         String trimmed = part.trim();

         if(trimmed.length() >= 2 && trimmed.chars().allMatch(c -> c == '.')) {
            throw new IllegalArgumentException(
               "'" + field + "' \"" + path + "\" leaves the server location with '..'.");
         }

         if(!part.isEmpty() && !".".equals(part) && (part.endsWith(".") || part.endsWith(" "))) {
            throw new IllegalArgumentException(
               "'" + field + "' \"" + path + "\" has a part that ends in a dot or a space; the " +
               "file system drops them, so the file would be saved under another name.");
         }
      }

      return clean;
   }

   private static final Pattern FTP_PATH = Pattern.compile("^ftp://([^:]+):?([^/]+)?/(.+)$");
   private static final Pattern BAD_CHARACTERS = Pattern.compile("[*\"|<>?]");
   private static final Pattern ENDS_OPEN = Pattern.compile(".*([/:\\\\])$");

   /** The Schedule page's own checks of the path of a file. */
   private static void requireValidPath(String path, String field) {
      String check = path.toLowerCase(Locale.ROOT);

      if(check.startsWith("ftp://")) {
         java.util.regex.Matcher ftp = FTP_PATH.matcher(check);

         if(!ftp.matches()) {
            throw new IllegalArgumentException(
               "'" + field + "' \"" + path + "\" is not a valid FTP path; use " +
               "ftp://<username>:<port>/<filename>.");
         }

         check = ftp.group(3);
      }

      if(!check.startsWith("sftp://") && BAD_CHARACTERS.matcher(check).find()) {
         throw new IllegalArgumentException(
            "'" + field + "' \"" + path + "\" contains characters a file path may not have: " +
            "<>*?\"|.");
      }

      if(ENDS_OPEN.matcher(check).matches()) {
         throw new IllegalArgumentException(
            "'" + field + "' \"" + path + "\" must end in a file name.");
      }
   }

   /**
    * The path info the Schedule tab's save stores for a file model ({@code getActionFromModel}):
    * a login with a secret id keeps the secret id, an FTP path keeps the user name and password
    * (a placeholder stands for a stored password), any other path no login at all.
    */
   private static ServerPathInfo info(ServerPathInfoModel model) {
      if(model.ftp()) {
         if(model.useCredential()) {
            return new ServerPathInfo(model);
         }

         return new ServerPathInfo(model.path(), model.username(), model.password());
      }

      return new ServerPathInfo(model.path(), null, null);
   }

   /**
    * The CSV settings of the CSV file Save to Disk writes, or null when no CSV file is saved.
    * The Schedule page requires the tables a CSV file exports; settings and tables for a
    * request without a CSV file are refused instead of dropped.
    *
    * @param stored the action's own settings, which the request's fields change.
    */
   static CSVConfig csv(SaveCsvSpec spec, boolean csvFile, int action, CSVConfig stored,
                        Lists lists)
   {
      String prefix = WizScheduleActions.field(action, "saveToDisk.csv");

      if(!csvFile) {
         if(spec != null) {
            throw new IllegalArgumentException(
               "'" + prefix + "' applies only when a CSV file is saved ('saveToDisk.files' has " +
               "no CSV entry).");
         }

         return null;
      }

      CSVConfigModel.Builder model = CSVConfigModel.builder().from(stored);

      if(spec != null) {
         if(spec.delimiter() != null) {
            model.delimiter(spec.delimiter());
         }

         if(spec.quote() != null) {
            model.quote(spec.quote());
         }

         if(spec.keepHeader() != null) {
            model.keepHeader(spec.keepHeader());
         }

         if(spec.tabDelimited() != null) {
            model.tabDelimited(spec.tabDelimited());
         }

         if(spec.tables() != null) {
            List<String> offered = lists.get(prefix + ".tables").tableAssemblies();
            List<String> chosen = new ArrayList<>();

            for(int k = 0; k < spec.tables().size(); k++) {
               String table = spec.tables().get(k) == null ? "" : spec.tables().get(k).trim();

               if(!offered.contains(table)) {
                  throw new IllegalArgumentException(
                     "'" + prefix + ".tables[" + k + "]' \"" + table + "\" is not a table the " +
                     "dashboard exports as CSV; use " + (offered.isEmpty() ? "none (the dashboard " +
                        "has none)" : "one of " + String.join(", ", offered)) + ".");
               }

               if(!chosen.contains(table)) {
                  chosen.add(table);
               }
            }

            model.selectedAssemblies(chosen);
         }
      }

      CSVConfig config = new CSVConfig(model.build());

      if(config.getExportAssemblies() == null || config.getExportAssemblies().isEmpty()) {
         throw new IllegalArgumentException(
            "'" + prefix + ".tables' is required: the Schedule page needs the tables a CSV file " +
            "exports (get_dashboard_schedule_options, section tableAssemblies).");
      }

      return config;
   }

   // Notification of Task Status

   /** Applies the Notification of Task Status part of an entry to the action. */
   static void notification(ViewsheetAction action, NotificationSpec spec, int index) {
      String prefix = WizScheduleActions.field(index, "notification");

      if(spec.to() != null) {
         String to = WizDashboardDeliveryService.joinAddresses(spec.to(), prefix + ".to", false);

         if(to.isEmpty()) {
            if(spec.onlyIfFailed() != null || spec.includeLink() != null) {
               throw new IllegalArgumentException(
                  "'" + prefix + "." + (spec.onlyIfFailed() != null ? "onlyIfFailed" :
                     "includeLink") + "' needs recipients: 'to' is empty, which turns the " +
                  "notification off.");
            }

            action.setNotifications(null);
            action.setNotifyError(false);
            action.setLink(false);
            return;
         }

         action.setNotifications(to);
      }
      else if(action.getNotifications() == null || action.getNotifications().isBlank()) {
         throw new IllegalArgumentException(
            "'" + prefix + ".to' is required: who is told that the task ran.");
      }

      if(spec.onlyIfFailed() != null) {
         action.setNotifyError(spec.onlyIfFailed());
      }

      if(spec.includeLink() != null) {
         action.setLink(spec.includeLink());
      }
   }

   // Alert

   /** Applies the Alert part of an entry to the action; the highlights must be the dashboard's. */
   static void alert(ViewsheetAction action, AlertSpec spec, int index, Lists lists) {
      String prefix = WizScheduleActions.field(index, "alert");

      if(spec.highlights() == null) {
         throw new IllegalArgumentException(
            "'" + prefix + ".highlights' is required: the highlights the action runs under " +
            "(an empty list runs it always).");
      }

      if(spec.highlights().isEmpty()) {
         action.setAlerts(null);
         return;
      }

      List<HighlightView> offered = lists.get(prefix + ".highlights").highlights();
      List<ScheduleAlert> alerts = new ArrayList<>();
      Set<String> seen = new LinkedHashSet<>();

      for(int k = 0; k < spec.highlights().size(); k++) {
         HighlightSpec highlight = spec.highlights().get(k);
         String at = prefix + ".highlights[" + k + "]";

         if(highlight == null || highlight.assembly() == null || highlight.assembly().isBlank() ||
            highlight.highlight() == null || highlight.highlight().isBlank())
         {
            throw new IllegalArgumentException(
               "'" + at + "' must name the assembly and the highlight.");
         }

         HighlightView found = null;

         for(HighlightView view : offered) {
            if(view.assembly().equals(highlight.assembly().trim()) &&
               view.highlight().equals(highlight.highlight().trim()))
            {
               found = view;
               break;
            }
         }

         if(found == null) {
            List<String> same = offered.stream()
               .filter(v -> v.assembly().equals(highlight.assembly().trim()))
               .map(HighlightView::highlight)
               .toList();
            throw new IllegalArgumentException(
               "'" + at + "' \"" + highlight.assembly() + "\" / \"" + highlight.highlight() +
               "\" is not a highlight of this dashboard; " + (same.isEmpty() ?
               "the dashboard lists " + (offered.isEmpty() ? "no highlights" : "the assemblies " +
                  String.join(", ", offered.stream().map(HighlightView::assembly).distinct()
                     .toList())) :
               "that assembly has " + String.join(", ", same)) + " (get_dashboard_schedule_" +
               "options, section highlights).");
         }

         if(!seen.add(found.assembly() + "\n" + found.highlight())) {
            throw new IllegalArgumentException(
               "'" + at + "' \"" + found.assembly() + "\" / \"" + found.highlight() + "\" is " +
               "named twice.");
         }

         ScheduleAlert alert = new ScheduleAlert();
         alert.setElementId(found.assembly());
         alert.setHighlightName(found.highlight());
         alerts.add(alert);
      }

      action.setAlerts(alerts.toArray(new ScheduleAlert[0]));
   }

   // Reading

   /** The Save to Disk section of an action as a read gives it, null when it saves nothing. */
   static SaveToDiskSpec saveToDiskOf(ViewsheetAction action, List<ServerLocation> locations) {
      int[] formats = action.getSaveFormats();

      if(formats == null || formats.length == 0) {
         return null;
      }

      List<Integer> ordered = new ArrayList<>();

      for(int format : formats) {
         ordered.add(format);
      }

      ordered.sort(null);
      List<SaveFileSpec> files = new ArrayList<>();
      boolean csv = false;

      for(int format : ordered) {
         ServerPathInfo info = action.getFilePathInfo(format);

         if(info == null) {
            continue;
         }

         csv |= format == FileFormatInfo.EXPORT_TYPE_CSV;
         String name = formatName(format);
         String path = info.getPath();
         String location = null;

         for(ServerLocation candidate : locations) {
            String folder = candidate.path();

            if(path != null && path.startsWith(folder) &&
               (path.length() == folder.length() || path.charAt(folder.length()) == '/' ||
                  path.charAt(folder.length()) == '\\'))
            {
               location = candidate.label();
               path = path.length() == folder.length() ? "" : path.substring(folder.length() + 1);
               break;
            }
         }

         String password = location == null && !info.isUseCredential() &&
            info.getPassword() != null && !info.getPassword().isEmpty() ?
            Util.PLACEHOLDER_PASSWORD : null;
         files.add(new SaveFileSpec(name == null ? String.valueOf(format) : name, location, path,
                                    location == null && !info.isUseCredential() ?
                                       info.getUsername() : null, password,
                                    location == null && info.isUseCredential() ?
                                       info.getSecretId() : null));
      }

      SaveCsvSpec csvSpec = null;
      CSVConfig config = action.getSaveCSVConfig();

      if(csv && config != null) {
         csvSpec = new SaveCsvSpec(config.getDelimiter(), config.getQuote(), config.isKeepHeader(),
                                   config.isTabDelimited(), config.getExportAssemblies());
      }

      return new SaveToDiskSpec(files, action.isSaveToServerMatch(),
                                action.isSaveToServerExpandSelections(),
                                action.isSaveToServerOnlyDataComponents(),
                                action.isSaveExportAllTabbedTables(), csvSpec);
   }

   /** The notification of an action as a read gives it, null when it notifies nobody. */
   static NotificationSpec notificationOf(ViewsheetAction action) {
      if(action.getNotifications() == null || action.getNotifications().isBlank()) {
         return null;
      }

      return new NotificationSpec(WizScheduleService.split(action.getNotifications()),
                                  action.isNotifyError(), action.isLink());
   }

   /** The alert of an action as a read gives it, null when the action always runs. */
   static AlertSpec alertOf(ViewsheetAction action) {
      ScheduleAlert[] alerts = action.getAlerts();

      if(alerts == null || alerts.length == 0) {
         return null;
      }

      List<HighlightSpec> highlights = new ArrayList<>();

      for(ScheduleAlert alert : alerts) {
         highlights.add(new HighlightSpec(alert.getElementId(), alert.getHighlightName()));
      }

      return new AlertSpec(highlights);
   }

   // The check that the save kept what was asked

   /**
    * What the save keeps of the files of an action as one text per format: the path, the login
    * and whether a password is set, never the password. A stored placeholder counts as a set
    * password.
    */
   static Map<Integer, String> fileSignatures(Map<Integer, ServerPathInfo> files) {
      Map<Integer, String> signatures = new LinkedHashMap<>();

      if(files == null) {
         return signatures;
      }

      for(Map.Entry<Integer, ServerPathInfo> entry : files.entrySet()) {
         ServerPathInfo info = entry.getValue();

         if(info == null) {
            continue;
         }

         signatures.put(entry.getKey(), "path " + info.getPath() + ", " + (info.isFTP() ?
            (info.isUseCredential() ? "secret " + info.getSecretId() : "user " +
               (info.getUsername() == null ? "" : info.getUsername()) + ", password " +
               (info.getPassword() == null || info.getPassword().isEmpty() ? "not set" : "set")) :
            "no login"));
      }

      return signatures;
   }

   /** The CSV settings as text; no settings are the defaults, as the save makes them. */
   static String csvSignature(CSVConfig config) {
      CSVConfig c = config == null ? new CSVConfig() : config;
      String quote = c.getQuote() == null ? "" : c.getQuote();
      List<String> tables = c.getExportAssemblies() == null ? List.of() : c.getExportAssemblies();
      return "delimiter " + c.getDelimiter() + ", quote " + quote + ", keepHeader " +
         c.isKeepHeader() + ", tabDelimited " + c.isTabDelimited() + ", tables " + tables;
   }

   /** The alerts as text, in the order the dashboard names them. */
   static String alertSignature(ScheduleAlert[] alerts) {
      List<String> list = new ArrayList<>();

      if(alerts != null) {
         for(ScheduleAlert alert : alerts) {
            list.add(alert.getElementId() + " / " + alert.getHighlightName());
         }
      }

      return String.join(", ", list);
   }
}
