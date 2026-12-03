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
import inetsoft.sree.schedule.ScheduleAction;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.sree.schedule.ServerPathInfo;
import inetsoft.sree.schedule.ViewsheetAction;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.web.admin.schedule.model.AddParameterDialogModel;
import inetsoft.web.admin.schedule.model.GeneralActionModel;
import inetsoft.web.admin.schedule.model.ServerLocation;
import inetsoft.web.composer.model.vs.DynamicValueModel;
import inetsoft.web.portal.model.CSVConfigModel;
import inetsoft.web.viewsheet.model.VSBookmarkInfoModel;
import inetsoft.web.wiz.service.WizScheduleService.ActionSpec;
import inetsoft.web.wiz.service.WizScheduleService.CsvSpec;
import inetsoft.web.wiz.service.WizScheduleService.EmailSpec;
import inetsoft.web.wiz.service.WizScheduleService.ParameterSpec;
import inetsoft.web.wiz.service.WizScheduleService.TaskRequest;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The pure parts of the {@code actions} of a schedule task request: the field names a refusal
 * carries ({@code actions[1].email.format}), the typed creation parameters, the CSV settings, the
 * shape an action is read back in, and the check that the Schedule tab's save kept what was
 * asked.
 *
 * <p>The Schedule tab's save drops, without a word, what the user may not set (the email delivery
 * option) and what it cannot resolve; {@link #requireKept} refuses that instead, naming the
 * field. A read gives an action in the shape a write takes, so what a read returned can be sent
 * back unchanged; a password is never read back, only a placeholder that stands for the stored
 * one.</p>
 */
final class WizScheduleActions {
   private WizScheduleActions() {
   }

   /** The only action kind this request writes: a dashboard export. */
   static final String DASHBOARD = "dashboard";

   /** The flat fields of a request that describe the one dashboard email, in the request's order. */
   private static List<String> flatFields(TaskRequest request) {
      List<String> flat = new ArrayList<>();

      if(request.path() != null && !request.path().isBlank()) {
         flat.add("path");
      }

      if(request.scope() != null && !request.scope().isBlank()) {
         flat.add("scope");
      }

      if(request.to() != null) {
         flat.add("to");
      }

      if(request.cc() != null) {
         flat.add("cc");
      }

      if(request.bcc() != null) {
         flat.add("bcc");
      }

      if(request.subject() != null) {
         flat.add("subject");
      }

      if(request.message() != null) {
         flat.add("message");
      }

      if(request.format() != null && !request.format().isBlank()) {
         flat.add("format");
      }

      if(request.bookmarks() != null) {
         flat.add("bookmarks");
      }

      return flat;
   }

   /** {@code actions} and the flat dashboard email fields are two ways to say one thing. */
   static void requireNoFlat(TaskRequest request) {
      List<String> flat = flatFields(request);

      if(!flat.isEmpty()) {
         throw new IllegalArgumentException(
            "'actions' and the flat dashboard fields (" + String.join(", ", flat.stream()
               .map(f -> "'" + f + "'").toList()) + ") are both given; use one.");
      }
   }

   /** The name of a field of the i-th action, for a refusal. */
   static String field(int index, String field) {
      return "actions[" + index + "]" + (field.isEmpty() ? "" : "." + field);
   }

   /** Refuses an entry that is not a dashboard action. */
   static void requireDashboard(ActionSpec spec, int index) {
      if(spec == null) {
         throw new IllegalArgumentException(
            "'" + field(index, "") + "' must be an object describing one dashboard action.");
      }

      String type = spec.type();

      if(type != null && !type.isBlank() && !DASHBOARD.equalsIgnoreCase(type.trim())) {
         throw new IllegalArgumentException(
            "'" + field(index, "type") + "' \"" + type + "\" is not an action this tool writes; " +
            "only \"" + DASHBOARD + "\" is (a dashboard sent by email). Other kinds of action " +
            "are changed through the task's editor model.");
      }
   }

   /**
    * The kinds a creation parameter can have, as the Schedule page's Add Parameter dialog lists
    * them.
    */
   private static final List<String> PARAMETER_TYPES = List.of(
      XSchema.STRING, XSchema.INTEGER, XSchema.DOUBLE, XSchema.DATE, XSchema.TIME,
      XSchema.TIME_INSTANT, XSchema.BOOLEAN);

   /** The dialog's kind of a type the request names (any case; the dialog's labels). */
   static String parameterType(String requested, String field) {
      if(requested == null || requested.isBlank()) {
         return XSchema.STRING;
      }

      String clean = requested.trim();

      for(String type : PARAMETER_TYPES) {
         if(type.equalsIgnoreCase(clean)) {
            return type;
         }
      }

      throw new IllegalArgumentException(
         "'" + field + "' \"" + requested + "\" is not a parameter type the Schedule page " +
         "offers; use one of " + String.join(", ", PARAMETER_TYPES) + ".");
   }

   /**
    * The creation parameters the request names, typed the way the Add Parameter dialog types
    * them. A value of the wrong type is refused naming {@code actions[i].parameters[j].value}
    * where the dialog's own conversion would quietly keep the text.
    */
   static List<AddParameterDialogModel> parameters(List<ParameterSpec> specs, int action) {
      List<AddParameterDialogModel> models = new ArrayList<>();

      if(specs == null) {
         return models;
      }

      Set<String> names = new LinkedHashSet<>();

      for(int j = 0; j < specs.size(); j++) {
         ParameterSpec spec = specs.get(j);
         String prefix = field(action, "parameters[" + j + "]");

         if(spec == null) {
            throw new IllegalArgumentException(
               "'" + prefix + "' must be an object with a name, a type and a value.");
         }

         if(spec.name() == null || spec.name().isBlank()) {
            throw new IllegalArgumentException("'" + prefix + ".name' is required.");
         }

         String name = spec.name().trim();

         if(!names.add(name)) {
            throw new IllegalArgumentException(
               "'" + prefix + ".name' \"" + name + "\" is named twice; a parameter is set once.");
         }

         String type = parameterType(spec.type(), prefix + ".type");
         String kind = valueKind(spec.valueType(), prefix + ".valueType");
         boolean array = Boolean.TRUE.equals(spec.array());

         // the parameter dialog stores an array through the list of its items; an expression or a
         // variable is one value, and storing it as an array writes the array's object text
         if(array && !DynamicValueModel.VALUE.equals(kind)) {
            throw new IllegalArgumentException(
               "'" + prefix + ".array' cannot be true for " +
               (DynamicValueModel.EXPRESSION.equals(kind) ? "an " : "a ") +
               kind.toLowerCase(java.util.Locale.ROOT) + " value: an array " +
               "parameter takes a list of values, and an expression or a variable gives one " +
               "value.");
         }

         if(spec.value() == null) {
            throw new IllegalArgumentException("'" + prefix + ".value' is required.");
         }

         String text;

         if(spec.value() instanceof List<?> list) {
            if(!array) {
               throw new IllegalArgumentException(
                  "'" + prefix + ".value' is a list; set 'array' to true to give an array " +
                  "parameter.");
            }

            List<String> items = new ArrayList<>();

            for(Object item : list) {
               items.add(item == null ? "" : item.toString().trim());
            }

            text = String.join(",", items.stream().map(i -> i.replace(",", "\\,")).toList());

            if(DynamicValueModel.VALUE.equals(kind)) {
               for(String item : items) {
                  requireTyped(type, item, prefix + ".value");
               }
            }
         }
         else {
            text = spec.value().toString().trim();

            if(DynamicValueModel.VALUE.equals(kind)) {
               if(array) {
                  for(String item : text.replace("\\,", "\n").split(",\\s*")) {
                     requireTyped(type, item.replace("\n", ","), prefix + ".value");
                  }
               }
               else {
                  requireTyped(type, text, prefix + ".value");
               }
            }
         }

         // the Add Parameter dialog sets the type on the value as well as on the parameter
         // (value.dataType = type): the request stores a dynamic value with that data type, and
         // reads a typed value back by it, so a value without one is stored as null
         models.add(AddParameterDialogModel.builder()
                       .name(name)
                       .type(type)
                       .array(array)
                       .value(new DynamicValueModel(text, kind, type))
                       .build());
      }

      return models;
   }

   private static String valueKind(String requested, String field) {
      if(requested == null || requested.isBlank() ||
         DynamicValueModel.VALUE.equalsIgnoreCase(requested.trim()))
      {
         return DynamicValueModel.VALUE;
      }

      for(String kind : List.of(DynamicValueModel.VARIABLE, DynamicValueModel.EXPRESSION)) {
         if(kind.equalsIgnoreCase(requested.trim())) {
            return kind;
         }
      }

      throw new IllegalArgumentException(
         "'" + field + "' \"" + requested + "\" is not a kind of value; use " +
         DynamicValueModel.VALUE + ", " + DynamicValueModel.VARIABLE + " or " +
         DynamicValueModel.EXPRESSION + ".");
   }

   /** Refuses a text that is not a value of the type; the dialog would keep it as plain text. */
   private static void requireTyped(String type, String text, String field) {
      String expected = switch(type) {
      case XSchema.INTEGER -> parses(() -> Integer.parseInt(text)) ? null : "a whole number";
      case XSchema.DOUBLE -> parses(() -> Double.parseDouble(text)) ? null : "a number";
      case XSchema.BOOLEAN -> "true".equalsIgnoreCase(text) || "false".equalsIgnoreCase(text) ?
         null : "true or false";
      case XSchema.DATE -> date("yyyy-MM-dd", text) ? null : "a date as yyyy-MM-dd";
      case XSchema.TIME -> date("HH:mm:ss", text) ? null : "a time as HH:mm:ss";
      case XSchema.TIME_INSTANT -> date("yyyy-MM-dd HH:mm:ss", text.replace("T", " ")) ? null :
         "a date and time as yyyy-MM-dd HH:mm:ss";
      default -> null;
      };

      if(expected != null) {
         throw new IllegalArgumentException(
            "'" + field + "' \"" + text + "\" is not " + expected + " (the parameter's type is " +
            type + ").");
      }
   }

   private static boolean parses(Runnable parse) {
      try {
         parse.run();
         return true;
      }
      catch(NumberFormatException e) {
         return false;
      }
   }

   private static boolean date(String pattern, String text) {
      SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.ROOT);
      format.setLenient(false);

      try {
         format.parse(text);
         return format.format(format.parse(text)).equals(text);
      }
      catch(ParseException e) {
         return false;
      }
   }

   /**
    * The CSV settings of a CSV email attachment, as the Action tab shows them when the format is
    * CSV; settings for another format are refused instead of dropped.
    */
   static CSVConfig csv(CsvSpec spec, String format, int index, CSVConfig stored) {
      if(!"CSV".equalsIgnoreCase(format)) {
         throw new IllegalArgumentException(
            "'" + field(index, "email.csv") + "' applies only to the CSV format (the action's " +
            "format is " + format + ").");
      }

      // the settings the request leaves out stay as the action has them (the table selection,
      // which this tool cannot set, included)
      CSVConfigModel.Builder model = CSVConfigModel.builder().from(stored);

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

      return new CSVConfig(model.build());
   }

   /**
    * One dashboard action in the shape a write takes: the dashboard and bookmarks, the creation
    * parameters and the email, with the password replaced by the placeholder that stands for the
    * stored one.
    *
    * @param model  the Schedule tab's model of the action.
    * @param action the action.
    */
   static ActionSpec specOf(GeneralActionModel model, ViewsheetAction action, String path,
                            String scope)
   {
      return specOf(model, action, path, scope, List.of());
   }

   /**
    * @param locations the server locations the Save to Disk action offers, to name a saved file
    *                  by its location as the Schedule page does.
    */
   static ActionSpec specOf(GeneralActionModel model, ViewsheetAction action, String path,
                            String scope, List<ServerLocation> locations)
   {
      List<String> bookmarks = new ArrayList<>();

      if(model.bookmarks() != null) {
         for(VSBookmarkInfoModel bookmark : model.bookmarks()) {
            bookmarks.add(bookmarkLabel(bookmark));
         }
      }

      List<ParameterSpec> parameters = new ArrayList<>();

      for(AddParameterDialogModel parameter : model.parameters()) {
         DynamicValueModel value = parameter.value();
         Object shown = value.getValue();

         if(shown instanceof Object[] items) {
            List<String> list = new ArrayList<>();

            for(Object item : items) {
               list.add(item == null ? "" : item.toString());
            }

            shown = list;
         }
         else if(shown != null) {
            shown = shown.toString();
         }

         parameters.add(new ParameterSpec(parameter.name(), parameter.type(),
                                          parameter.array(), shown,
                                          value.getType() == null ? null :
                                             value.getType().toLowerCase(Locale.ROOT)));
      }

      return new ActionSpec(DASHBOARD, path, scope, bookmarks, parameters,
                            emailOf(model, action),
                            WizScheduleDelivery.saveToDiskOf(action, locations),
                            WizScheduleDelivery.notificationOf(action),
                            WizScheduleDelivery.alertOf(action));
   }

   /** The email of an action, null when the action sends none. */
   private static EmailSpec emailOf(GeneralActionModel model, ViewsheetAction action) {
      if(action.getEmails() == null || action.getEmails().isBlank()) {
         return null;
      }

      CsvSpec csv = null;

      if("CSV".equalsIgnoreCase(action.getFileFormat()) && model.csvExportModel() != null) {
         CSVConfigModel config = model.csvExportModel();
         csv = new CsvSpec(config.delimiter(), config.quote(), config.keepHeader(),
                           config.tabDelimited());
      }

      boolean usesSecret = action.isUseCredential();
      String password = !usesSecret && action.getPassword() != null &&
         !action.getPassword().isEmpty() ? Util.PLACEHOLDER_PASSWORD : null;
      return new EmailSpec(WizScheduleService.split(action.getEmails()),
                           WizScheduleService.split(action.getCCAddresses()),
                           WizScheduleService.split(action.getBCCAddresses()),
                           action.getSubject(),
                           WizMessageText.ofStored(action.getMessage(), action.isMessageHtml()),
                           action.getFileFormat(),
                           action.getAttachmentName(), action.isCompressFile(), password,
                           usesSecret ? action.getSecretId() : null, action.isDeliverLink(),
                           action.isMatchLayout(), action.isExpandSelections(),
                           action.isOnlyDataComponents(), action.isExportAllTabbedTables(), csv);
   }

   /** A bookmark as the request names it: {@code name(owner)}, the Schedule page's own label. */
   private static String bookmarkLabel(VSBookmarkInfoModel bookmark) {
      return bookmark.owner() == null ? bookmark.name() :
         bookmark.name() + "(" + bookmark.owner().getName() + ")";
   }

   /**
    * Refuses an action the Schedule tab's save changed on the way: its email delivery option not
    * held (the recipients, the format and the layout come back empty), or a field it cannot keep.
    *
    * @param asked     the actions built from the request, in the request's order.
    * @param candidate the task the save would store.
    */
   static void requireKept(List<Asked> asked, ScheduleTask candidate) {
      if(candidate.getActionCount() != asked.size()) {
         throw new IllegalArgumentException(
            "The Schedule page would keep " + candidate.getActionCount() + " of the " +
            asked.size() + " actions in 'actions'; the others are not allowed for you.");
      }

      for(int i = 0; i < asked.size(); i++) {
         ViewsheetAction want = asked.get(i).action();
         ScheduleAction stored = candidate.getAction(i);

         if(!(stored instanceof ViewsheetAction got)) {
            throw new IllegalArgumentException(
               "'" + field(i, "") + "' would not be kept as a dashboard action.");
         }

         if(!Objects.equals(want.getViewsheet(), got.getViewsheet())) {
            throw new IllegalArgumentException(
               "'" + field(i, "path") + "' would not be kept: the Schedule page saves another " +
               "dashboard.");
         }

         if(want.getEmails() != null && !want.getEmails().isBlank() &&
            (got.getEmails() == null || got.getEmails().isBlank()))
         {
            throw new SecurityException(
               "You do not have permission to deliver a dashboard by email from a schedule " +
               "('" + field(i, "email") + "'; the email delivery schedule option).");
         }

         // everything the save's sanitizer restores from the stored action for a user without the
         // email delivery option, and what the save itself rewrites
         requireSame(i, "email.to", WizScheduleService.split(want.getEmails()),
                     WizScheduleService.split(got.getEmails()));

         // an action that sends no email has none of its fields to keep: the save clears them,
         // and the request never set them
         if(want.getEmails() != null && !want.getEmails().isBlank()) {
            requireEmailKept(i, want, got);
         }

         // the sections of the request that the save's sanitizer clears or restores for a user
         // without the matching schedule option, and what it rewrites
         if(asked.get(i).notification()) {
            requireSame(i, "notification.to", WizScheduleService.split(want.getNotifications()),
                        WizScheduleService.split(got.getNotifications()));
            requireSame(i, "notification.onlyIfFailed", want.isNotifyError(),
                        got.isNotifyError());
            requireSame(i, "notification.includeLink", want.isLink(), got.isLink());
         }

         if(asked.get(i).alert()) {
            requireSame(i, "alert.highlights",
                        WizScheduleDelivery.alertSignature(want.getAlerts()),
                        WizScheduleDelivery.alertSignature(got.getAlerts()));
         }

         if(asked.get(i).files() != null) {
            requireSavedKept(i, want, got, asked.get(i).files());
         }
      }
   }

   /** The fields of an email the save's sanitizer restores or the save itself rewrites. */
   private static void requireEmailKept(int i, ViewsheetAction want, ViewsheetAction got) {
      requireSame(i, "email.cc", want.getCCAddresses(), got.getCCAddresses());
      requireSame(i, "email.bcc", want.getBCCAddresses(), got.getBCCAddresses());
      requireSame(i, "email.subject", want.getSubject(), got.getSubject());
      requireSame(i, "email.message", want.getMessage(), got.getMessage());

      // an empty attachment name is derived from the dashboard by the save
      if(want.getAttachmentName() != null && !want.getAttachmentName().isBlank()) {
         requireSame(i, "email.attachmentName", want.getAttachmentName(),
                     got.getAttachmentName());
      }

      requireSame(i, "email.format", want.getFileFormat(), got.getFileFormat());

      // the save keeps the CSV settings of an email only for the CSV format
      if("CSV".equalsIgnoreCase(want.getFileFormat())) {
         requireSame(i, "email.csv", csvSignature(want.getEmailCSVConfig()),
                     csvSignature(got.getEmailCSVConfig()));
      }

      requireSame(i, "email.bundledAsZip", want.isCompressFile(), got.isCompressFile());
      requireSame(i, "email.deliverLink", want.isDeliverLink(), got.isDeliverLink());
      requireSame(i, "email.matchLayout", want.isMatchLayout(), got.isMatchLayout());
      requireSame(i, "email.expandSelections", want.isExpandSelections(),
                  got.isExpandSelections());
      requireSame(i, "email.onlyDataComponents", want.isOnlyDataComponents(),
                  got.isOnlyDataComponents());
      requireSame(i, "email.exportAllTabbedTables", want.isExportAllTabbedTables(),
                  got.isExportAllTabbedTables());
      requireSame(i, "email.password", hasPassword(want), hasPassword(got));
      requireSame(i, "email.secretId", secret(want), secret(got));
   }

   /** One dashboard action as the request asked for it, and which sections the request carried. */
   record Asked(ViewsheetAction action, WizScheduleDelivery.SaveFiles files, boolean notification,
                boolean alert)
   {
   }

   /** The files and layout Save to Disk was asked to keep; a user without the option keeps none. */
   private static void requireSavedKept(int i, ViewsheetAction want, ViewsheetAction got,
                                        WizScheduleDelivery.SaveFiles files)
   {
      Map<Integer, ServerPathInfo> wanted = new LinkedHashMap<>();

      for(int j = 0; j < files.formats().size(); j++) {
         wanted.put(files.formats().get(j), files.infos().get(j));
      }

      Map<Integer, String> wantSign = WizScheduleDelivery.fileSignatures(wanted);
      Map<Integer, String> gotSign = WizScheduleDelivery.fileSignatures(got.getFilePathsMap());

      for(int j = 0; j < files.formats().size(); j++) {
         int format = files.formats().get(j);
         requireSame(i, "saveToDisk.files[" + j + "]", wantSign.get(format),
                     gotSign.get(format));
      }

      for(Integer format : gotSign.keySet()) {
         if(!wantSign.containsKey(format)) {
            String name = WizScheduleDelivery.formatName(format);
            throw new IllegalArgumentException(
               "'" + field(i, "saveToDisk.files") + "' would not be kept as given: the Schedule " +
               "page would also save a " + (name == null ? "type " + format : name) + " file (" +
               gotSign.get(format) + ") that the request does not name.");
         }
      }

      if(files.formats().isEmpty()) {
         return;
      }

      requireSame(i, "saveToDisk.matchLayout", want.isSaveToServerMatch(),
                  got.isSaveToServerMatch());
      requireSame(i, "saveToDisk.expandSelections", want.isSaveToServerExpandSelections(),
                  got.isSaveToServerExpandSelections());
      requireSame(i, "saveToDisk.onlyDataComponents", want.isSaveToServerOnlyDataComponents(),
                  got.isSaveToServerOnlyDataComponents());
      requireSame(i, "saveToDisk.exportAllTabbedTables", want.isSaveExportAllTabbedTables(),
                  got.isSaveExportAllTabbedTables());

      if(files.formats().contains(FileFormatInfo.EXPORT_TYPE_CSV)) {
         requireSame(i, "saveToDisk.csv", WizScheduleDelivery.csvSignature(want.getSaveCSVConfig()),
                     WizScheduleDelivery.csvSignature(got.getSaveCSVConfig()));
      }
   }

   /** The CSV settings as text; no settings are the defaults, as the save makes them. */
   private static String csvSignature(CSVConfig config) {
      CSVConfig c = config == null ? new CSVConfig() : config;
      String quote = c.getQuote() == null ? "" : c.getQuote();
      return "delimiter " + c.getDelimiter() + ", quote " + quote + ", keepHeader " +
         c.isKeepHeader() + ", tabDelimited " + c.isTabDelimited();
   }

   private static boolean hasPassword(ViewsheetAction action) {
      return !action.isUseCredential() && action.getPassword() != null &&
         !action.getPassword().isEmpty();
   }

   private static String secret(ViewsheetAction action) {
      return action.isUseCredential() ? action.getSecretId() : null;
   }

   private static void requireSame(int index, String name, Object want, Object got) {
      if(!Objects.equals(blank(want), blank(got))) {
         throw new IllegalArgumentException(
            "'" + field(index, name) + "' would not be kept as given (" + shown(want) +
            "): the Schedule page saves " + shown(got) + " for you" +
            (name.startsWith("email.") ? " (a user without the email delivery schedule option " +
               "cannot change an email's fields)." :
             name.startsWith("saveToDisk") ? " (a user without the Save to Disk schedule " +
               "option cannot change the files an action saves)." :
             name.startsWith("notification") ? " (a user without the Notification of Task " +
               "Status schedule option cannot change it)." : "."));
      }
   }

   private static Object blank(Object value) {
      return value instanceof String text && text.isBlank() ? null : value;
   }

   private static String shown(Object value) {
      Object clean = blank(value);
      return clean == null ? "nothing" : "\"" + clean + "\"";
   }
}
