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

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import inetsoft.report.StyleConstants;
import inetsoft.report.TableDataDescriptor;
import inetsoft.report.TableDataPath;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.VSTableLens;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.filter.CrossFilter;
import inetsoft.report.filter.Highlight;
import inetsoft.report.filter.HighlightGroup;
import inetsoft.report.filter.TextHighlight;
import inetsoft.report.internal.Util;
import inetsoft.report.internal.binding.Field;
import inetsoft.report.internal.table.PresenterRef;
import inetsoft.report.internal.table.TableHighlightAttr;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.Condition;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.JunctionOperator;
import inetsoft.uql.XCondition;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.asset.TableAssembly;
import inetsoft.uql.asset.Worksheet;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.CalcTableVSAssembly;
import inetsoft.uql.viewsheet.CalendarVSAssembly;
import inetsoft.uql.viewsheet.internal.CalendarVSAssemblyInfo;
import inetsoft.uql.viewsheet.BorderColors;
import inetsoft.uql.viewsheet.CheckBoxVSAssembly;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.CrosstabVSAssembly;
import inetsoft.uql.viewsheet.FormatInfo;
import inetsoft.uql.viewsheet.RadioButtonVSAssembly;
import inetsoft.uql.viewsheet.SelectionListVSAssembly;
import inetsoft.uql.viewsheet.SelectionTreeVSAssembly;
import inetsoft.uql.viewsheet.TableDataVSAssembly;
import inetsoft.uql.viewsheet.TabVSAssembly;
import inetsoft.uql.viewsheet.TableVSAssembly;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.VSFormat;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.ChartAggregateRef;
import inetsoft.uql.viewsheet.graph.ChartRef;
import inetsoft.uql.viewsheet.graph.GanttChartInfo;
import inetsoft.uql.viewsheet.graph.RadarChartInfo;
import inetsoft.uql.viewsheet.graph.GraphTypes;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.GaugeVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.InputVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.SelectionBaseVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.TabVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.TableDataVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.TitledVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.util.Catalog;
import inetsoft.util.Tool;
import inetsoft.util.CoreTool;
import inetsoft.util.UserMessage;
import inetsoft.web.adhoc.model.AlignmentInfo;
import inetsoft.web.adhoc.model.FormatInfoModel;
import inetsoft.web.adhoc.model.chart.ChartFormatConstants;
import inetsoft.web.composer.model.vs.VSObjectFormatInfoModel;
import inetsoft.web.composer.vs.controller.FormatPainterService;
import inetsoft.web.composer.vs.controller.FormatPainterServiceProxy;
import inetsoft.web.composer.vs.dialog.PresenterPropertySupport;
import inetsoft.web.composer.vs.objects.command.SetCurrentFormatCommand;
import inetsoft.web.composer.vs.objects.event.FormatVSObjectEvent;
import inetsoft.web.composer.vs.objects.event.GetVSObjectFormatEvent;
import inetsoft.web.vswizard.handler.VSWizardBindingHandler;
import inetsoft.web.wiz.binding.CalcTableService;
import inetsoft.web.wiz.dispatch.CapturingCommandDispatcher;
import inetsoft.web.wiz.dispatch.CommandErrorException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.awt.Font;
import java.awt.Insets;
import java.security.Principal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Applies assembly-level formatting through the Composer's own format service.
 *
 * <p>{@code VSObjectFormatInfoModel} is CSS-shaped — {@code color}, {@code backgroundColor},
 * {@code font}, {@code align}, {@code format}/{@code formatSpec}, and the four border sides —
 * so it passes straight through without an alias layer.
 */
@Service
public class ViewsheetFormatService {
   @Autowired
   public ViewsheetFormatService(ViewsheetSessionService sessions,
                                 FormatPainterServiceProxy painter,
                                 CalcTableService calcService,
                                 VSWizardBindingHandler bindingHandler)
   {
      this.sessions = sessions;
      this.painter = painter;
      this.calcService = calcService;
      this.bindingHandler = bindingHandler;
   }

   /**
    * @param assemblies the assemblies to format; at least one
    * @param format     the format to apply; may be null only when {@code reset} is true
    * @param reset      clear formatting back to the default rather than applying {@code format}
    * @param target     {@code "object"} (default, when null/blank) formats the whole assembly;
    *                   {@code "title"} formats only that assembly's own title-bar text, distinct
    *                   from a chart's axis titles or any other sub-region; {@code "text"} formats
    *                   a single chart's {@code text}-aesthetic-bound field (its data labels);
    *                   {@code "data"} formats a Crosstab/Table's body cells per cell, bypassing
    *                   the table-style gate that strips whole-object background/borders/alignment
    *                   (a user-set whole-object foreground already wins over the style);
    *                   {@code "header"} does the same for the HEADER (row/column dimension label)
    *                   cells; {@code "headerRow"} does the same for only a Crosstab's header
    *                   band (every header row above the data -- not the row labels);
    *                   {@code "cell"}, {@code "measureText"} and {@code "measureBar"}
    *                   format a Selection List/Tree's item labels, measure text and measure bar
    *                   separately, each for one tree {@code level} or all -- see
    *                   {@link #requireTarget}
    * @param field      required when {@code target} is {@code "text"} — the column currently
    *                   bound to the chart's text aesthetic channel. Optional when {@code target}
    *                   is {@code "data"} or {@code "header"}: scopes the write to one named
    *                   column of a plain Table's body/header cells (matched against that
    *                   column's currently rendered header text) instead of the whole
    *                   body/header; null/blank keeps today's whole-table behavior. Against a
    *                   Crosstab it names one aggregate (its rendered measure header, its data
    *                   path header, or its base column when unambiguous) and scopes the write to
    *                   that measure's body cells (including totals) or header cells. Required
    *                   when {@code target} is {@code "field"}: the chart field (its full name,
    *                   as the binding reports it) whose value format to set. Unused for any
    *                   other target.
    * @param level      the 0-based tree level a {@code "cell"}, {@code "measureText"} or
    *                   {@code "measureBar"} write is limited to (0 is the top level); null writes
    *                   every level. Refused with any other target
    * @param formatKeys the names of the keys the caller's JSON {@code format} object carried
    *                   with a non-null value, captured before parsing so a key the target cannot
    *                   apply is refused by name rather than mistaken for a model default; null
    *                   for a request built in Java, which skips that check
    * @param cellPath   optional, {@code "data"} target only, Crosstab only: the row-dimension
    *                   members (in bound order) followed by the column-dimension members (in
    *                   bound order) of one summary/grand-total cell -- the same tuple
    *                   {@link inetsoft.report.filter.CrossFilterDataDescriptor} appends the
    *                   measure to as the last element of its own {@code TableDataPath.getPath()}
    *                   -- scoping the write to that single cell instead of every cell {@code
    *                   field} matches. Requires {@code field} (it names the measure; {@code
    *                   cellPath} does not repeat it). Refused outright against a plain Table: a
    *                   Table's body {@code TableDataPath} is always just the one-element column
    *                   header, with no row/dimension-member information to match a tuple against.
    *                   Null/empty keeps today's whole-measure behavior.
    */
   public record FormatRequest(List<String> assemblies,
                               VSObjectFormatInfoModel format,
                               boolean reset,
                               String target,
                               String field,
                               Set<String> formatKeys,
                               Integer level,
                               List<String> cellPath)
   {
      /** Kept for existing callers that predate {@code target}/{@code field} — defaults both. */
      public FormatRequest(List<String> assemblies, VSObjectFormatInfoModel format, boolean reset) {
         this(assemblies, format, reset, null, null, null, null, null);
      }

      /** Kept for existing callers that predate {@code field} — defaults it to null. */
      public FormatRequest(List<String> assemblies, VSObjectFormatInfoModel format, boolean reset,
                           String target)
      {
         this(assemblies, format, reset, target, null, null, null, null);
      }

      /** Kept for existing callers that predate {@code formatKeys} — no raw keys. */
      public FormatRequest(List<String> assemblies, VSObjectFormatInfoModel format, boolean reset,
                           String target, String field)
      {
         this(assemblies, format, reset, target, field, null, null, null);
      }

      /** Kept for existing callers that predate {@code level} — writes every level. */
      public FormatRequest(List<String> assemblies, VSObjectFormatInfoModel format, boolean reset,
                           String target, String field, Set<String> formatKeys)
      {
         this(assemblies, format, reset, target, field, formatKeys, null, null);
      }

      /** Kept for existing callers that predate {@code cellPath} — no cell-level scoping. */
      public FormatRequest(List<String> assemblies, VSObjectFormatInfoModel format, boolean reset,
                           String target, String field, Set<String> formatKeys, Integer level)
      {
         this(assemblies, format, reset, target, field, formatKeys, level, null);
      }

      /**
       * Reads {@code format} as a plain object, supplying the polymorphic type id ourselves.
       *
       * <p>{@code FormatInfoModel} is annotated {@code @JsonTypeInfo(use = Id.CLASS,
       * property = "type")}, so Jackson rejected any format that did not carry
       * {@code "type": "inetsoft.web.composer.model.vs.VSObjectFormatInfoModel"}. Every documented
       * usage of set_format failed with a 400 — an empty {@code {}} included — and the only way to
       * succeed was for the caller to name an internal Java class, precisely the leak this API
       * exists to prevent.
       *
       * <p>Taking the value as a {@code JsonNode} is what actually bypasses the resolver. Neither
       * {@code @JsonTypeInfo(use = Id.NONE)} nor {@code @JsonDeserialize(using = …)} on the record
       * component works: for a polymorphic property Jackson runs the {@code TypeDeserializer}
       * before either one gets a say.
       */
      @JsonCreator
      public static FormatRequest fromJson(@JsonProperty("assemblies") List<String> assemblies,
                                           @JsonProperty("format") JsonNode format,
                                           @JsonProperty("reset") boolean reset,
                                           @JsonProperty("target") String target,
                                           @JsonProperty("field") String field,
                                           @JsonProperty("level") Integer level,
                                           @JsonProperty("cellPath") List<String> cellPath)
      {
         return new FormatRequest(assemblies, parseFormat(format, "set_format"), reset, target,
                                  field, formatKeys(format), level, cellPath);
      }

      /** The keys of a JSON {@code format} object whose value is not JSON null. */
      static Set<String> formatKeys(JsonNode format) {
         Set<String> keys = new LinkedHashSet<>();

         if(format != null && format.isObject()) {
            format.fields().forEachRemaining(entry -> {
               if(entry.getValue() != null && !entry.getValue().isNull()) {
                  keys.add(entry.getKey());
               }
            });
         }

         return keys;
      }
   }

   /**
    * @param assembly the calc table's name
    * @param row      0-based design-grid row
    * @param col      0-based design-grid column
    * @param format   the format to apply; may be null only when {@code reset} is true
    * @param reset    clear this cell's own format back to inherited, rather than applying
    *                 {@code format}
    * @param formatKeys see {@link FormatRequest}; null for a request built in Java
    */
   public record CellFormatRequest(String assembly, Integer row, Integer col,
                                   VSObjectFormatInfoModel format, boolean reset,
                                   Set<String> formatKeys)
   {
      /** Kept for existing callers that predate {@code formatKeys} — no raw keys. */
      public CellFormatRequest(String assembly, Integer row, Integer col,
                               VSObjectFormatInfoModel format, boolean reset)
      {
         this(assembly, row, col, format, reset, null);
      }

      /** @see FormatRequest#fromJson -- same reason: bypasses Jackson's polymorphic resolver. */
      @JsonCreator
      public static CellFormatRequest fromJson(@JsonProperty("assembly") String assembly,
                                               @JsonProperty("row") Integer row,
                                               @JsonProperty("col") Integer col,
                                               @JsonProperty("format") JsonNode format,
                                               @JsonProperty("reset") boolean reset)
      {
         return new CellFormatRequest(assembly, row, col,
                                      parseFormat(format, "set_calc_cell_format"), reset,
                                      FormatRequest.formatKeys(format));
      }
   }

   /**
    * @param toolName the calling MCP tool's name (e.g. {@code "set_format"},
    *                 {@code "set_calc_cell_format"}), named in any thrown message so it points
    *                 at the tool the caller actually used, not whichever one first defined this
    *                 shared parsing.
    * @see FormatRequest#fromJson for why this reads {@code format} as a raw {@code JsonNode}.
    */
   static VSObjectFormatInfoModel parseFormat(JsonNode format, String toolName) {
      if(format == null || format.isNull()) {
         return null;
      }

      ObjectNode object = ((ObjectNode) format).deepCopy();
      object.put("type", VSObjectFormatInfoModel.class.getName());
      coerceAlign(object, toolName);
      coerceBorderStyles(object, toolName);

      VSObjectFormatInfoModel model;

      try {
         model = MAPPER.treeToValue(object, VSObjectFormatInfoModel.class);
      }
      catch(JsonProcessingException e) {
         throw new IllegalArgumentException(
            toolName + " could not read 'format': " + e.getOriginalMessage(), e);
      }

      deriveDateSpec(model);
      validateFormatSpec(model, toolName);
      validatePresenterProperties(model, toolName);
      return model;
   }

   /**
    * Refuses {@code presenterProperties} that cannot be stored, before anything is written: an
    * empty {@code presenter} to put them on, a presenter that does not load, a name that is not
    * one of its properties, or a value of the wrong type. With no {@code presenter} in the
    * request the properties go on the presenter already stored, which the painter checks.
    */
   private static void validatePresenterProperties(VSObjectFormatInfoModel model, String toolName) {
      Map<String, Object> properties = model.getPresenterProperties();

      if(properties == null || properties.isEmpty()) {
         return;
      }

      String presenter = model.getPresenter();

      if(presenter != null && presenter.isBlank()) {
         throw new IllegalArgumentException(
            toolName + ": 'presenterProperties' cannot be set together with an empty 'presenter'.");
      }

      if(presenter != null) {
         try {
            PresenterPropertySupport.validate(presenter, properties);
         }
         catch(IllegalArgumentException e) {
            throw new IllegalArgumentException(toolName + ": " + e.getMessage(), e);
         }
      }
   }

   /**
    * Bug #77597: fills in the {@code dateSpec} half of the Composer's two-field date contract.
    *
    * <p>{@code FormatPainterService} reads a {@code DateFormat}'s pattern from {@code formatSpec}
    * only when {@code dateSpec} is {@code "Custom"}; otherwise it uses {@code dateSpec} itself as
    * the pattern. The Composer's own Format pane always sends {@code dateSpec}. This API documents
    * only {@code format}/{@code formatSpec}, so a caller's {@code "MMM dd, yyyy"} arrived with a
    * null {@code dateSpec}, the painter stored a null pattern, and the cells rendered the
    * {@code yyyy-MM-dd} default while the call reported success.
    *
    * <p>Derived the way {@code FormatInfoModel.fixDateSpec} does, but matching the named styles
    * case-insensitively: {@code FULL}/{@code LONG}/{@code MEDIUM}/{@code SHORT} become
    * {@code dateSpec} with no {@code formatSpec}; any other non-empty pattern becomes
    * {@code "Custom"}. An explicit {@code dateSpec} is kept, only canonicalized; an empty
    * {@code formatSpec} is left as it is (the default pattern, as before).
    */
   private static void deriveDateSpec(VSObjectFormatInfoModel model) {
      if(model == null || !XConstants.DATE_FORMAT.equals(model.getFormat())) {
         return;
      }

      String dateSpec = model.getDateSpec();

      if(dateSpec != null && !dateSpec.isBlank()) {
         String named = namedDateStyle(dateSpec);

         if(named != null) {
            model.setDateSpec(named);
         }
         else if(CUSTOM_DATE_SPEC.equalsIgnoreCase(dateSpec.trim())) {
            model.setDateSpec(CUSTOM_DATE_SPEC);
         }

         return;
      }

      String spec = model.getFormatSpec();

      if(spec == null || spec.isEmpty()) {
         return;
      }

      String named = namedDateStyle(spec);

      if(named != null) {
         model.setDateSpec(named);
         model.setFormatSpec(null);
      }
      else {
         model.setDateSpec(CUSTOM_DATE_SPEC);
      }
   }

   /** The upper-case named date style {@code spec} names, ignoring case; null if none. */
   private static String namedDateStyle(String spec) {
      String upper = spec.trim().toUpperCase(Locale.ROOT);
      return NAMED_DATE_STYLES.contains(upper) ? upper : null;
   }

   /**
    * Bug #77597: refuses a pattern the renderer cannot build.
    *
    * <p>{@code TableFormat.getFormat} catches a bad pattern at render time and shows the value
    * unformatted, so a pattern stored verbatim but unusable is another silent no-op. The same
    * date factory the renderer uses, {@code CoreTool.createDateFormat}, is tried for a custom
    * date, time or timestamp pattern. A decimal pattern is tried with the JDK
    * {@code DecimalFormat}, which accepts StyleBI's extended suffix forms ({@code #,##0K},
    * {@code #.#B}, ...); {@code ExtendedDecimalFormat} itself is not used because its static
    * initializer needs the server's configuration, which a request-body parse must not.
    * The message stays on one line: a failure here surfaces through the request-body error
    * handler, which reports only the cause's first line.
    */
   private static void validateFormatSpec(VSObjectFormatInfoModel model, String toolName) {
      if(model == null) {
         return;
      }

      String type = model.getFormat();
      String spec = model.getFormatSpec();
      String dateSpec = model.getDateSpec();

      // A DateFormat whose explicit dateSpec is neither a named style nor "Custom" is a pattern
      // in its own right: the painter stores dateSpec as the pattern. Validate it the same way.
      if(XConstants.DATE_FORMAT.equals(type) && dateSpec != null && !dateSpec.isBlank() &&
         !CUSTOM_DATE_SPEC.equals(dateSpec) && namedDateStyle(dateSpec) == null)
      {
         spec = dateSpec;
      }

      if(type == null || spec == null || spec.isEmpty()) {
         return;
      }

      boolean dateLike = XConstants.DATE_FORMAT.equals(type) &&
         (dateSpec == null || !NAMED_DATE_STYLES.contains(dateSpec)) ||
         XConstants.TIME_FORMAT.equals(type) || XConstants.TIMEINSTANT_FORMAT.equals(type);

      try {
         if(dateLike) {
            CoreTool.createDateFormat(spec, Locale.getDefault());
         }
         else if(XConstants.DECIMAL_FORMAT.equals(type)) {
            new DecimalFormat(spec, new DecimalFormatSymbols(Locale.getDefault()));
         }
      }
      catch(IllegalArgumentException e) {
         String cause = e.getMessage() == null ? e.getClass().getSimpleName() :
            e.getMessage().lines().findFirst().orElse("").trim();
         // Not chained: the body-error handler reports the most specific cause, which must be
         // this message (naming the pattern), not the JDK's bare "Illegal pattern character".
         throw new IllegalArgumentException(
            toolName + " could not use formatSpec '" + spec + "' for " + type + ": " + cause);
      }
   }

   private static final String CUSTOM_DATE_SPEC = "Custom";
   private static final Set<String> NAMED_DATE_STYLES = Set.of("FULL", "LONG", "MEDIUM", "SHORT");

   /**
    * Lets {@code align} be written as a word.
    *
    * <p>This API documents its format as CSS-shaped and lists {@code align} beside
    * {@code color} and {@code backgroundColor}, so a caller writes {@code align: "center"}.
    * Underneath it is an {@code AlignmentInfo} with {@code halign}/{@code valign}, and Jackson
    * threw on the string — during body conversion, where Spring wraps the failure in
    * {@code HttpMessageNotReadableException} and answers with a **bodyless 400**. So the
    * documented usage failed with no message at all.
    *
    * <p>Accepting the word is the right half of the fix: "center" has one sensible meaning, and
    * the alternative is asking callers to learn an internal model this API exists to hide. Both
    * axes are accepted, together or separately, and the object form still works.
    */
   private static void coerceAlign(ObjectNode object, String toolName) {
      JsonNode align = object.get("align");

      if(align == null || !align.isTextual()) {
         return;
      }

      ObjectNode alignment = object.objectNode();

      for(String word : align.asText().trim().toLowerCase().split("\\s+")) {
         if(word.isEmpty()) {
            continue;
         }

         switch(word) {
         case "left" -> alignment.put("halign", "Left");
         case "center" -> alignment.put("halign", "Center");
         case "right" -> alignment.put("halign", "Right");
         case "top" -> alignment.put("valign", "Top");
         case "middle" -> alignment.put("valign", "Middle");
         case "bottom" -> alignment.put("valign", "Bottom");
         default -> throw new IllegalArgumentException(
            toolName + " could not read 'align': '" + word + "' is not an alignment. " +
            "Horizontal: left, center, right. Vertical: top, middle, bottom. " +
            "Both may be given together, as \"center middle\".");
         }
      }

      object.set("align", alignment);
   }

   /**
    * Lets the four border styles be written as CSS words.
    *
    * <p>The underlying model is asymmetric: {@code FormatInfoModel.getBorderStyle} <em>reads</em>
    * "solid"/"dashed"/"dotted"/"double", while the write goes through
    * {@code FormatPainterService}, which does {@code Integer.parseInt} on the same field. So the
    * word this API documents — and the word that comes back out of it — could never be written,
    * and failed with a raw {@code For input string: "solid"} naming no field at all.
    *
    * <p>A number still passes through untouched, for a caller that already has the constant.
    */
   private static void coerceBorderStyles(ObjectNode object, String toolName) {
      for(int i = 0; i < BORDER_STYLES.size(); i++) {
         String side = BORDER_STYLES.get(i);
         String widthField = BORDER_WIDTHS.get(i);

         // Consumed here whatever happens: nothing downstream reads it, so leaving it in the
         // payload is what made it a silent no-op. See coerceBorderWidth.
         JsonNode width = object.remove(widthField);
         JsonNode style = object.get(side);

         if(style == null && width == null) {
            continue;
         }

         if(style != null && !style.isTextual()) {
            continue;
         }

         String word = style == null ? "solid" : style.asText().trim().toLowerCase();

         if(word.chars().allMatch(Character::isDigit)) {
            if(width != null) {
               throw new IllegalArgumentException(
                  toolName + " got both '" + side + "' as a line constant (" + word + ") and '" +
                  widthField + "'. The constant already encodes the weight, so honouring both " +
                  "is ambiguous. Drop '" + widthField + "', or give '" + side + "' as a word.");
            }

            continue;
         }

         object.put(side, String.valueOf(toLineConstant(word, width, side, widthField, toolName)));
      }
   }

   /**
    * Folds a CSS border width into the line constant, which is where StyleBI keeps weight.
    *
    * <p>{@code FormatPainterService} builds its {@code Insets} from the four <em>style</em>
    * fields alone — {@code borderTopWidth} and its siblings are never read on the write path.
    * They are part of {@code FormatInfoModel} and are documented by this tool's own schema, so a
    * caller asking for a 3px border got a thin one and nothing said otherwise. Consuming the
    * field and folding it into the constant makes the documented parameter mean something.
    *
    * <p>Weight only exists for two families: solid (thin/medium/thick) and dash
    * (dash/medium/large). There is no thick dotted or thick double line, so those combinations
    * fail loud rather than quietly rendering a thin one — the same failure in a new disguise.
    */
   private static int toLineConstant(String word, JsonNode width, String side,
                                     String widthField, String toolName)
   {
      Integer px = coerceBorderWidth(width, widthField, toolName);

      if(px != null && px == 0) {
         return StyleConstants.NO_BORDER;
      }

      boolean weighted = px != null && px > 1;

      return switch(word) {
         case "none" -> StyleConstants.NO_BORDER;
         case "solid" -> !weighted ? StyleConstants.THIN_LINE
            : px == 2 ? StyleConstants.MEDIUM_LINE : StyleConstants.THICK_LINE;
         case "dashed" -> !weighted ? StyleConstants.DASH_LINE
            : px == 2 ? StyleConstants.MEDIUM_DASH : StyleConstants.LARGE_DASH;
         case "dotted", "double" -> {
            if(weighted) {
               throw new IllegalArgumentException(
                  toolName + " cannot apply '" + widthField + "' to a " + word + " border: " +
                  "StyleBI has no weighted " + word + " line. Use a solid or dashed border for " +
                  "a thicker line, or drop '" + widthField + "'.");
            }

            yield "dotted".equals(word) ? StyleConstants.DOT_LINE : StyleConstants.DOUBLE_LINE;
         }
         // Weight words carry their own thickness, so a width alongside them is a contradiction
         // rather than extra detail.
         case "thin", "medium", "thick" -> {
            if(px != null) {
               throw new IllegalArgumentException(
                  toolName + " got '" + side + "' as '" + word + "', which already sets the " +
                  "weight, together with '" + widthField + "'. Drop one — use 'solid' with a " +
                  "width, or the weight word on its own.");
            }

            yield "thin".equals(word) ? StyleConstants.THIN_LINE
               : "medium".equals(word) ? StyleConstants.MEDIUM_LINE : StyleConstants.THICK_LINE;
         }
         default -> throw new IllegalArgumentException(
            toolName + " could not read '" + side + "': '" + word + "' is not a border " +
            "style. Accepted: none, solid, dashed, dotted, double, thin, medium, thick. " +
            "A StyleBI line constant is accepted as a number.");
      };
   }

   /** Accepts 3, "3" and "3px"; refuses anything else by name rather than dropping it. */
   private static Integer coerceBorderWidth(JsonNode width, String widthField, String toolName) {
      if(width == null || width.isNull()) {
         return null;
      }

      if(width.isNumber()) {
         return width.asInt();
      }

      String text = width.asText().trim().toLowerCase();

      if(text.endsWith("px")) {
         text = text.substring(0, text.length() - 2).trim();
      }

      try {
         return Integer.valueOf(text);
      }
      catch(NumberFormatException e) {
         throw new IllegalArgumentException(
            toolName + " could not read '" + widthField + "': '" + width.asText() + "' is not a " +
            "width. Give a number of pixels, e.g. 1, 2 or 3 (\"2px\" is accepted).");
      }
   }

   /**
    * Bug #79229: {@code activeTab} addresses the selected-tab format a Tab keeps under
    * {@link TabVSAssemblyInfo#ACTIVE_TAB_PATH}, which the whole-object target never reaches (and a
    * write to {@code object} recolors every tab). Only a Tab has that path, so on any other
    * assembly the write would be inert and the request is refused. Fails open only when the
    * viewsheet cannot be resolved.
    */
   private static void refuseActiveTabOnNonTab(Viewsheet viewsheet, List<String> names) {
      if(viewsheet == null) {
         return;
      }

      List<String> offenders = new ArrayList<>();

      for(String name : names) {
         VSAssembly assembly = viewsheet.getAssembly(name);

         if(!(assembly instanceof TabVSAssembly)) {
            offenders.add("'" + name + "' is " +
                          (assembly == null ? "not found" : assembly.getClass().getSimpleName()));
         }
      }

      if(!offenders.isEmpty()) {
         throw new IllegalArgumentException(
            "set_format: target 'activeTab' only applies to a Tab; " +
            String.join("; ", offenders) + ". The request was not applied. Use target 'object' " +
            "for the whole assembly.");
      }
   }

   private static boolean isCalendarTarget(String target) {
      return CALENDAR_HEADER.equals(target) || CALENDAR_GRID.equals(target);
   }

   /**
    * Bug #79228: {@code calendarHeader}/{@code calendarGrid} address regions only a Calendar has;
    * on any other assembly the path written would be inert, so the request is refused. Fails open
    * only when the viewsheet cannot be resolved.
    */
   private static void refuseCalendarTargetOnNonCalendar(Viewsheet viewsheet, List<String> names,
                                                         String target)
   {
      if(viewsheet == null) {
         return;
      }

      List<String> offenders = new ArrayList<>();

      for(String name : names) {
         VSAssembly assembly = viewsheet.getAssembly(name);

         if(!(assembly instanceof CalendarVSAssembly)) {
            offenders.add("'" + name + "' is " +
                          (assembly == null ? "not found" : assembly.getClass().getSimpleName()));
         }
      }

      if(!offenders.isEmpty()) {
         String camel = CALENDAR_HEADER.equals(target) ? "calendarHeader" : "calendarGrid";
         throw new IllegalArgumentException(
            "set_format: target '" + camel + "' only applies to a Calendar; " +
            String.join("; ", offenders) + ". The request was not applied. Use target 'header' " +
            "or 'data' for a Table or Crosstab, or 'object' for the whole assembly.");
      }
   }

   /**
    * The Calendar format path for {@code calendarHeader} (the month/year title, shared by both
    * views) or {@code calendarGrid} (the date grid: the month grid in month view, the year grid in
    * year view).
    */
   private static TableDataPath calendarPath(RuntimeViewsheet rvs, String name, String target) {
      if(CALENDAR_HEADER.equals(target)) {
         return CalendarVSAssemblyInfo.CALENDAR_TITLE_PATH;
      }

      Viewsheet viewsheet = rvs == null ? null : rvs.getViewsheet();
      VSAssembly assembly = viewsheet == null ? null : viewsheet.getAssembly(name);

      if(assembly instanceof CalendarVSAssembly calendar &&
         ((CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo()).isYearView())
      {
         return CalendarVSAssemblyInfo.CALENDAR_YEAR_PATH;
      }

      return CalendarVSAssemblyInfo.CALENDAR_MONTH_PATH;
   }

   /**
    * Refuses {@code target:"title"} for an assembly that has no title bar. Only an assembly whose
    * info is a {@link TitledVSAssemblyInfo} renders a title, so a write to the title path of any
    * other kind is inert. Fails open when the viewsheet, the assembly or its info cannot be
    * resolved, and never looks at whether the title is currently visible.
    */
   private static void refuseTitleOnUntitledAssemblies(Viewsheet viewsheet, List<String> names) {
      if(viewsheet == null) {
         return;
      }

      List<String> offenders = new ArrayList<>();

      for(String name : names) {
         VSAssembly assembly = viewsheet.getAssembly(name);
         VSAssemblyInfo info = assembly == null ? null : assembly.getVSAssemblyInfo();

         if(info != null && !(info instanceof TitledVSAssemblyInfo)) {
            offenders.add("'" + name + "' is a " + assembly.getClass().getSimpleName() +
                          ", which has no title bar");
         }
      }

      if(!offenders.isEmpty()) {
         throw new IllegalArgumentException(
            "set_format: target 'title' only applies to an assembly with a title bar (chart, " +
            "table, crosstab, freehand table, calendar, range slider, selection list/tree, " +
            "check box, radio button); " + String.join("; ", offenders) + ". The request was " +
            "not applied. Use target 'object' to format the whole assembly.");
      }
   }

   /**
    * Refuses {@code target:"text"} for an assembly that is not a chart (including one that is not
    * found), which the per-chart painter would otherwise cast unguarded. Fails open only when the
    * viewsheet itself cannot be resolved.
    */
   private static void refuseTextOnNonChart(Viewsheet viewsheet, String name) {
      if(viewsheet == null) {
         return;
      }

      VSAssembly assembly = viewsheet.getAssembly(name);

      if(!(assembly instanceof ChartVSAssembly)) {
         throw new IllegalArgumentException(
            "set_format: target 'text' only applies to a chart; '" + name + "' is " +
            (assembly == null ? "not found" : assembly.getClass().getSimpleName()) + ".");
      }
   }

   /**
    * Bug #80935: a chart text region stores its alignment as one int and the painter writes the
    * whole int from the request, so an {@code align} naming one axis clears the other. The other
    * targets have that axis filled in from what is stored ({@link #seededEvents}); these go
    * through the painter's per-chart route, which has no read of a region's current alignment
    * this service can call before writing, so the write is refused rather than allowed to clear
    * the unsent axis. Both axes, or neither (a reset), still go through.
    */
   private static void refuseOneAxisChartAlign(FormatRequest request, String target) {
      AlignmentInfo align = request.reset() || request.format() == null ? null :
         request.format().getAlign();

      if(!isOneAxis(align)) {
         return;
      }

      String name = "text".equals(target) ? "text" : chartRegionDisplayName(target);
      String sent = align.getHalign() != null ? "halign" : "valign";
      String missing = align.getHalign() != null ? "valign" : "halign";

      throw new IllegalArgumentException(
         "set_format: target '" + name + "' needs both alignment axes in 'align'; got only " +
         sent + ". A chart text region keeps one alignment value, so the " + missing +
         " left out would be cleared. Send both, e.g. " +
         "{\"halign\":\"Right\",\"valign\":\"Middle\"}.");
   }

   private static boolean isChartRegionTarget(String target) {
      return AXIS_LABEL.equals(target) || AXIS_LABEL2.equals(target) ||
         LEGEND_TITLE_TARGET.equals(target) || LEGEND_CONTENT_TARGET.equals(target) ||
         PLOT_LABEL.equals(target);
   }

   /** The {@code camelCase} name a caller wrote for one of {@link #isChartRegionTarget}'s targets. */
   private static String chartRegionDisplayName(String target) {
      if(AXIS_LABEL.equals(target)) {
         return "axisLabel";
      }

      if(AXIS_LABEL2.equals(target)) {
         return "axisLabel2";
      }

      if(LEGEND_TITLE_TARGET.equals(target)) {
         return "legendTitle";
      }

      if(LEGEND_CONTENT_TARGET.equals(target)) {
         return "legendContent";
      }

      return "plotLabel";
   }

   /**
    * The {@link ChartFormatConstants} region {@code isChartRegionTarget}'s target writes to --
    * {@code axisLabel}/{@code axisLabel2} are the primary/secondary value axis's tick-label
    * region (not the axis title, a separate region set_chart_region_properties already covers).
    */
   private static String chartRegionConstant(String target) {
      if(AXIS_LABEL.equals(target)) {
         return ChartFormatConstants.LEFT_Y_AXIS;
      }

      if(AXIS_LABEL2.equals(target)) {
         return ChartFormatConstants.RIGHT_Y_AXIS;
      }

      if(LEGEND_TITLE_TARGET.equals(target)) {
         return ChartFormatConstants.LEGEND_TITLE;
      }

      if(LEGEND_CONTENT_TARGET.equals(target)) {
         return ChartFormatConstants.LEGEND_CONTENT;
      }

      return ChartFormatConstants.PLOT_AREA;
   }

   /**
    * The number of legends the chart renders, or -1 when it cannot be measured; the range of
    * valid {@code legend_content} indexes. Package-private so a test can stand in for the laid-out
    * graph.
    */
   int legendContentCount(RuntimeViewsheet rvs, String chartName) {
      Viewsheet vs = rvs == null ? null : rvs.getViewsheet();
      VSAssembly assembly = vs == null ? null : vs.getAssembly(chartName);

      if(!(assembly instanceof ChartVSAssembly chart)) {
         return -1;
      }

      ChartRegionResolver.Legends legends = ChartRegionResolver.legends(rvs, chart);
      return legends.measured() ? legends.count() : -1;
   }

   /**
    * {@code plotLabel}'s per-chart column names: every measure actually bound to the chart's x or
    * y shelf, by full name -- the same {@code getXFields()}/{@code getYFields()} (design-time, not
    * runtime) shelves, and the same full-name match, that
    * {@code FormatPainterService.getChartRegionFormat} itself uses to resolve a {@code ChartRef}
    * via {@code chartInfo.getFieldByName(columnName, false)}, so every name this returns is
    * guaranteed to resolve back to the same {@code ChartRef} object there. Unlike
    * {@code axisLabel}/{@code legendTitle}/{@code legendContent}, a data label's
    * {@code TextFormat} is owned by the bound measure ({@code ChartAggregateRef.getTextFormat()}),
    * not by a chart-wide region descriptor -- {@code GraphGenerator.fixGraphProperties} only falls
    * back to the chart-wide {@code PlotDescriptor.getTextFormat()} when a rendered element
    * resolves no measure at all (bug 80443). Both shelves are checked because the measure can be
    * on either one (e.g. a horizontal bar chart has its measure on x).
    */
   private static String[] resolvePlotLabelColumnNames(Viewsheet viewsheet, String name) {
      VSAssembly assembly = viewsheet == null ? null : viewsheet.getAssembly(name);

      if(!(assembly instanceof ChartVSAssembly)) {
         // refuseChartRegionTargetOnNonChart already rejected this before the mutate ran.
         return new String[0];
      }

      VSChartInfo chartInfo = ((ChartVSAssembly) assembly).getVSChartInfo();
      LinkedHashSet<String> names = new LinkedHashSet<>();

      for(ChartRef ref : chartInfo.getXFields()) {
         if(ref.isMeasure()) {
            names.add(ref.getFullName());
         }
      }

      for(ChartRef ref : chartInfo.getYFields()) {
         if(ref.isMeasure()) {
            names.add(ref.getFullName());
         }
      }

      if(names.isEmpty()) {
         throw new IllegalArgumentException(
            "set_format: 'plotLabel' found no bound measure on chart '" + name + "' to format " +
            "data labels for -- a data label belongs to a measure bound on the x or y shelf.");
      }

      return names.toArray(new String[0]);
   }

   /**
    * Refuses a chart-region target ({@code axisLabel}, {@code axisLabel2}, {@code legendTitle},
    * {@code legendContent}, {@code plotLabel}) for an assembly that is not a chart, which the
    * per-chart painter would otherwise cast unguarded -- same reasoning as
    * {@link #refuseTextOnNonChart}. Fails open only when the viewsheet cannot be resolved.
    */
   private static void refuseChartRegionTargetOnNonChart(Viewsheet viewsheet, List<String> names,
                                                         String target)
   {
      if(viewsheet == null) {
         return;
      }

      List<String> offenders = new ArrayList<>();

      for(String name : names) {
         VSAssembly assembly = viewsheet.getAssembly(name);

         if(!(assembly instanceof ChartVSAssembly)) {
            offenders.add("'" + name + "' is " +
                          (assembly == null ? "not found" : assembly.getClass().getSimpleName()));
         }
      }

      if(!offenders.isEmpty()) {
         throw new IllegalArgumentException(
            "set_format: target '" + chartRegionDisplayName(target) + "' only applies to a " +
            "chart; " + String.join("; ", offenders) + ". The request was not applied.");
      }
   }

   /**
    * Refuses {@code axisLabel2} for a chart with no secondary (right) Y-axis configured -- most
    * charts never set a measure's {@code secondaryY}, so this is the common case, not an edge one.
    * Without this, {@code FormatPainterService.getChartRegionFormat}'s {@code RIGHT_Y_AXIS} branch
    * reaches {@code ChartRegionHandler.getAxisColumnName}, which has no null guard for an absent
    * axis area and throws an unhandled NullPointerException (bug #80443 follow-up).
    *
    * <p>Reuses {@link ChartRegionResolver}, the same binding+graph answer
    * {@code set_chart_region_properties}'s own {@code y2} target already refuses against, rather
    * than a second, parallel notion of "does this chart have a secondary axis".
    */
   private static void refuseAxisLabel2WithoutSecondaryAxis(RuntimeViewsheet rvs,
                                                             List<String> names)
   {
      if(rvs == null) {
         return;
      }

      Viewsheet viewsheet = rvs.getViewsheet();
      List<String> offenders = new ArrayList<>();

      for(String name : names) {
         VSAssembly assembly = viewsheet == null ? null : viewsheet.getAssembly(name);

         if(!(assembly instanceof ChartVSAssembly chart)) {
            // Not a chart at all -- already refused by refuseChartRegionTargetOnNonChart.
            continue;
         }

         ChartRegionResolver.Axes axes = ChartRegionResolver.resolve(rvs, chart);

         if(!axes.has("y2")) {
            offenders.add("'" + name + "' has " + (axes.ordered().isEmpty()
               ? "no axes at all"
               : "only: " + String.join(", ", axes.ordered())));
         }
         else if(!ChartRegionResolver.fromBinding(chart.getVSChartInfo()).contains("y2")) {
            // The engine drew a y2 (percent scale, date comparison) with no field bound to it.
            // It has no axis area to read a column from, so there is nothing to format.
            throw new IllegalArgumentException(
               "set_format: target 'axisLabel2' cannot be applied: chart '" + name + "' " +
               engineDrawnAxisReason("y2") + " Use 'axisLabel' for the primary axis.");
         }
      }

      if(!offenders.isEmpty()) {
         throw new IllegalArgumentException(
            "set_format: target 'axisLabel2' requires a secondary (right) Y-axis; " +
            String.join("; ", offenders) + ". A secondary axis exists only when a measure uses " +
            "the secondary axis, or the engine created one (date comparison, percent scale). " +
            "Use 'axisLabel' for the primary axis, or configure a secondary axis first.");
      }
   }

   /**
    * Refuses {@code axisLabel} (the primary value axis's tick labels) for a chart that has no
    * primary axis to format (bug #81455). A tree, treemap, sunburst or map has no axes at all, and
    * a polar chart (pie, donut, radar) has no left-Y axis area, so the write reached
    * {@code ChartRegionHandler.getAxisColumnName} with no axis area and ended in a raw HTTP 500.
    * Mirrors {@link #refuseAxisLabel2WithoutSecondaryAxis}, which refuses the secondary side.
    */
   private static void refuseAxisLabelWithoutAxis(RuntimeViewsheet rvs, List<String> names) {
      if(rvs == null || rvs.getViewsheet() == null) {
         return;
      }

      List<String> offenders = new ArrayList<>();

      for(String name : names) {
         if(!(rvs.getViewsheet().getAssembly(name) instanceof ChartVSAssembly chart)) {
            // Not a chart at all -- already refused by refuseChartRegionTargetOnNonChart.
            continue;
         }

         ChartRegionResolver.Axes axes = ChartRegionResolver.resolve(rvs, chart);
         VSChartInfo info = chart.getVSChartInfo();
         boolean rect = info == null || GraphTypes.isRect(info.getRTChartType());

         if(!axes.has("y")) {
            offenders.add("'" + name + "' has " + (axes.ordered().isEmpty()
               ? "no axes at all"
               : "only: " + String.join(", ", axes.ordered())));
         }
         else if(!rect) {
            offenders.add("'" + name + "' is a polar chart, whose axis labels are not addressable " +
                          "through this target (use set_chart_region_format with region " +
                          "'axis_labels' and axis 'y')");
         }
      }

      if(!offenders.isEmpty()) {
         throw new IllegalArgumentException(
            "set_format: target 'axisLabel' requires a chart with a primary (left) Y-axis; " +
            String.join("; ", offenders) + ". The request was not applied.");
      }
   }

   /**
    * Refuses a legend format write on a chart that renders no legend at all (funnel, waterfall,
    * radar, or any chart without an aesthetic binding), or, for a legend index, one past the
    * legends the chart renders. Without this the write is accepted, applies to nothing and is
    * reported as success (bug #81456).
    *
    * <p>Only a positive answer refuses: a chart with no laid-out graph yet ({@code measured} is
    * false) is let through as before, and so is a chart whose legends are switched off, because
    * their format is still stored on the descriptors. Reuses {@link ChartRegionResolver}, the
    * answer {@code set_chart_region_properties} already refuses a legend index against.
    *
    * @param index the 0-based legend index, or null when the write addresses every legend
    */
   private static void requireRenderedLegend(RuntimeViewsheet rvs, ChartVSAssembly chart,
                                             String assembly, String tool, String what,
                                             Integer index)
   {
      ChartRegionResolver.Legends legends = ChartRegionResolver.legends(rvs, chart);

      if(!legends.measured()) {
         return;
      }

      int count = legends.count();

      if(count > 0 && (index == null || index < count)) {
         return;
      }

      if(ChartRegionResolver.hiddenLegends(rvs, chart).any()) {
         return;
      }

      throw new IllegalArgumentException(
         tool + ": " + what + " needs a rendered legend, but " + (count == 0
            ? "chart '" + assembly + "' renders no legend"
            : "chart '" + assembly + "' renders " + count + " legend(s), so legend index " +
              index + " is out of range") +
         ". A legend exists per aesthetic field bound to the chart (get_chart_aesthetics shows " +
         "which, list_chart_elements lists the rendered legends). The request was not applied.");
   }

   /** {@code legendTitle}/{@code legendContent} on charts that render no legend. */
   private static void refuseLegendTargetWithoutLegend(RuntimeViewsheet rvs, List<String> names,
                                                       String target)
   {
      if(rvs == null || rvs.getViewsheet() == null) {
         return;
      }

      for(String name : names) {
         if(rvs.getViewsheet().getAssembly(name) instanceof ChartVSAssembly chart) {
            requireRenderedLegend(rvs, chart, name, "set_format",
                                  "target '" + chartRegionDisplayName(target) + "'", null);
         }
      }
   }

   /**
    * {@code optionText} writes the one detail-row format path a CheckBox/RadioButton's option
    * labels all share today; any other assembly has no such path.
    */
   private static void refuseOptionTextOnNonOption(Viewsheet viewsheet, List<String> names) {
      if(viewsheet == null) {
         return;
      }

      List<String> offenders = new ArrayList<>();

      for(String name : names) {
         VSAssembly assembly = viewsheet.getAssembly(name);

         if(!(assembly instanceof CheckBoxVSAssembly) &&
            !(assembly instanceof RadioButtonVSAssembly))
         {
            offenders.add("'" + name + "' is " +
                          (assembly == null ? "not found" : assembly.getClass().getSimpleName()));
         }
      }

      if(!offenders.isEmpty()) {
         throw new IllegalArgumentException(
            "set_format: target 'optionText' only applies to a CheckBox or RadioButton; " +
            String.join("; ", offenders) + ". The request was not applied.");
      }
   }

   /**
    * {@code inputLabel} writes to {@link InputVSAssemblyInfo#getLabelInfo()}, which only an
    * {@code InputVSAssemblyInfo}-backed assembly (Text Input, Combo Box, Check Box, Radio
    * Button, Slider, Spinner) has.
    */
   private static void refuseInputLabelOnNonInput(Viewsheet viewsheet, List<String> names) {
      if(viewsheet == null) {
         return;
      }

      List<String> offenders = new ArrayList<>();

      for(String name : names) {
         VSAssembly assembly = viewsheet.getAssembly(name);
         VSAssemblyInfo info = assembly == null ? null : assembly.getVSAssemblyInfo();

         if(!(info instanceof InputVSAssemblyInfo)) {
            offenders.add("'" + name + "' is " +
                          (assembly == null ? "not found" : assembly.getClass().getSimpleName()));
         }
      }

      if(!offenders.isEmpty()) {
         throw new IllegalArgumentException(
            "set_format: target 'inputLabel' only applies to a Text Input, Combo Box, Check " +
            "Box, Radio Button, Slider or Spinner; " + String.join("; ", offenders) +
            ". The request was not applied.");
      }
   }

   private static final List<String> BORDER_STYLES =
      List.of("borderTopStyle", "borderLeftStyle", "borderBottomStyle", "borderRightStyle");

   /** Index-aligned with {@link #BORDER_STYLES}. */
   private static final List<String> BORDER_WIDTHS =
      List.of("borderTopWidth", "borderLeftWidth", "borderBottomWidth", "borderRightWidth");

   private static final ObjectMapper MAPPER = new ObjectMapper();

   /** Normalized (lower-cased) form of target {@code calendarHeader}, see requireTarget. */
   private static final String CALENDAR_HEADER = "calendarheader";
   /** Normalized (lower-cased) form of target {@code calendarGrid}, see requireTarget. */
   private static final String CALENDAR_GRID = "calendargrid";
   /** Target that formats the viewsheet itself rather than a named assembly. */
   private static final String VIEWSHEET = "viewsheet";
   /** Normalized (lower-cased) form of target {@code activeTab}, see requireTarget. */
   private static final String ACTIVE_TAB = "activetab";
   /**
    * Normalized (lower-cased) form of target {@code headerRow}, see requireTarget: a Crosstab's
    * header band only (every header row above the data, all columns).
    */
   private static final String HEADER_ROW = "headerrow";
   /** Normalized (lower-cased) form of target {@code axisLabel}, see requireTarget. */
   private static final String AXIS_LABEL = "axislabel";
   /** Normalized (lower-cased) form of target {@code axisLabel2}, see requireTarget. */
   private static final String AXIS_LABEL2 = "axislabel2";
   /** Normalized (lower-cased) form of target {@code legendTitle}, see requireTarget. */
   private static final String LEGEND_TITLE_TARGET = "legendtitle";
   /** Normalized (lower-cased) form of target {@code legendContent}, see requireTarget. */
   private static final String LEGEND_CONTENT_TARGET = "legendcontent";
   /** Normalized (lower-cased) form of target {@code plotLabel}, see requireTarget. */
   private static final String PLOT_LABEL = "plotlabel";
   /** Normalized (lower-cased) form of target {@code optionText}, see requireTarget. */
   private static final String OPTION_TEXT = "optiontext";
   /** Normalized (lower-cased) form of target {@code inputLabel}, see requireTarget. */
   private static final String INPUT_LABEL_TARGET = "inputlabel";
   /** Normalized (lower-cased) form of target {@code measureBarNegative}, see isSelectionRegionTarget. */
   private static final String MEASURE_BAR_NEGATIVE = "measurebarnegative";

   /**
    * What a {@code set_format} call reports back.
    *
    * @param warnings things the call applied only partly or could not confirm: messages the
    *                 Composer's format engine raised (e.g. a number format on a string column),
    *                 a read-back that found a written cell without the requested format, and
    *                 the session's own post-write warnings. Empty when nothing warned. A request
    *                 that cannot take effect at all is refused with a 400 instead.
    */
   public record FormatResult(List<String> warnings) {
   }

   /**
    * One chart text sub-region addressed the way the Composer's chart format pane does.
    *
    * @param assembly the chart's name
    * @param region   {@code axis_labels}, {@code axis_title}, {@code legend_title},
    *                 {@code legend_content} or {@code target_label}
    * @param axis     {@code x}, {@code x2}, {@code y} or {@code y2}; required for
    *                 {@code axis_labels} and {@code axis_title}
    * @param field    the axis column (full name) for {@code axis_labels}; defaults to the first
    *                 field on the axis' shelf
    * @param index    the legend index ({@code legend_content}, default 0) or the target index
    *                 ({@code target_label}, required)
    * @param format   the font/colour to write; null when reading or resetting
    * @param reset    clear the region's own format back to the default
    */
   public record ChartRegionFormatRequest(String assembly, String region, String axis,
                                          String field, Integer index,
                                          VSObjectFormatInfoModel format, boolean reset,
                                          Set<String> formatKeys)
   {
      /** Kept for callers built in Java that carry no raw keys. */
      public ChartRegionFormatRequest(String assembly, String region, String axis, String field,
                                      Integer index, VSObjectFormatInfoModel format,
                                      boolean reset)
      {
         this(assembly, region, axis, field, index, format, reset, null);
      }

      @JsonCreator
      public static ChartRegionFormatRequest fromJson(
         @JsonProperty("assembly") String assembly, @JsonProperty("region") String region,
         @JsonProperty("axis") String axis, @JsonProperty("field") String field,
         @JsonProperty("index") Integer index, @JsonProperty("format") JsonNode format,
         @JsonProperty("reset") boolean reset)
      {
         return new ChartRegionFormatRequest(assembly, region, axis, field, index,
                                             parseFormat(format, "set_chart_region_format"), reset,
                                             FormatRequest.formatKeys(format));
      }
   }

   /**
    * The effective format of a chart sub-region, read back after a write or on request.
    *
    * @param definedKeys on a read, the keys of {@code format} the user stored on the region
    *                    ({@code color, backgroundColor, backgroundAlpha, font, align, format});
    *                    the other keys are defaults, so an empty list means the region was never
    *                    formatted (Bug #82419). Null (omitted from the JSON) after a write, and
    *                    when the answer is not known.
    */
   public record ChartRegionFormatResult(VSObjectFormatInfoModel format, List<String> warnings,
                                         @JsonInclude(JsonInclude.Include.NON_NULL)
                                         List<String> definedKeys)
   {
      public ChartRegionFormatResult(VSObjectFormatInfoModel format, List<String> warnings) {
         this(format, warnings, null);
      }
   }

   private record ChartRegion(String painterRegion, String column, int index) {
   }

   private static ChartRegion resolveChartRegion(RuntimeViewsheet rvs, ChartRegionFormatRequest r) {
      String tool = "chart region format";

      if(r.assembly() == null || r.assembly().isBlank()) {
         throw new IllegalArgumentException(tool + ": 'assembly' is required.");
      }

      VSAssembly assembly = rvs.getViewsheet().getAssembly(r.assembly());

      if(!(assembly instanceof ChartVSAssembly chart)) {
         throw new IllegalArgumentException(
            tool + ": '" + r.assembly() + "' is not a chart.");
      }

      String region = r.region() == null ? "" : r.region().trim().toLowerCase().replace('-', '_');
      String axis = r.axis() == null ? null : r.axis().trim().toLowerCase();

      if(axis != null && !Set.of("x", "x2", "y", "y2").contains(axis)) {
         throw new IllegalArgumentException(
            tool + ": 'axis' must be x, x2, y or y2; got '" + r.axis() + "'.");
      }

      switch(region) {
      case "axis_labels":
      case "axis_title":
         if(axis == null) {
            throw new IllegalArgumentException(
               tool + ": region '" + region + "' requires 'axis' (x, x2, y or y2).");
         }

         break;
      case "legend_title":
      case "legend_content":
         break;
      case "target_label":
         if(r.index() == null || r.index() < 0 ||
            r.index() >= chart.getChartDescriptor().getTargetCount())
         {
            throw new IllegalArgumentException(
               tool + ": region 'target_label' requires 'index' of an existing target line (chart '" +
               r.assembly() + "' has " + chart.getChartDescriptor().getTargetCount() + ").");
         }

         break;
      default:
         throw new IllegalArgumentException(
            tool + ": 'region' must be one of axis_labels, axis_title, legend_title, " +
            "legend_content, target_label; got '" + r.region() + "'.");
      }

      int index = r.index() == null ? 0 : r.index();

      if(axis != null && axis.endsWith("2") &&
         ("axis_title".equals(region) || "axis_labels".equals(region)) &&
         Arrays.stream(Objects.requireNonNullElse(axisRefs(chart, axis), new ChartRef[0]))
            .noneMatch(ViewsheetFormatService::isSecondaryY) &&
         ChartRegionResolver.resolve(rvs, chart).has(axis))
      {
         throw new IllegalArgumentException(
            tool + ": chart '" + r.assembly() + "' " + engineDrawnAxisReason(axis));
      }

      if("axis_title".equals(region)) {
         if(axis.endsWith("2")) {
            ChartRef[] refs = axisRefs(chart, axis);

            if(refs == null || java.util.Arrays.stream(refs).noneMatch(
               ViewsheetFormatService::isSecondaryY))
            {
               throw new IllegalArgumentException(
                  tool + ": chart '" + r.assembly() + "' renders no " + axis + " axis (no " +
                  "measure is on the secondary axis), so there is no " + axis +
                  " title to format.");
            }
         }

         else {
            // Bug #81455: a title for an axis the chart does not draw was stored and reported as
            // success. Same evidence axis_labels uses: a field on that axis's shelf (a candle's
            // price fields stand in for an empty y shelf).
            ChartRef[] refs = axisRefs(chart, axis);
            boolean engineFields =
               ChartRegionResolver.engineAxisRefs(chart.getVSChartInfo(), axis).length > 0;

            if((refs == null || refs.length == 0) && !engineFields) {
               throw new IllegalArgumentException(
                  tool + ": chart '" + r.assembly() + "' has no field on the " + axis +
                  " axis, so it renders no " + axis + " axis and there is no " + axis +
                  " title to format.");
            }
         }

         return new ChartRegion(axis + "_title", null, index);
      }

      if("legend_title".equals(region)) {
         return new ChartRegion(ChartFormatConstants.LEGEND_TITLE, null, index);
      }

      if("legend_content".equals(region)) {
         return new ChartRegion(ChartFormatConstants.LEGEND_CONTENT, null, index);
      }

      if("target_label".equals(region)) {
         return new ChartRegion(FormatPainterService.TARGET_LABEL_BY_INDEX, null, index);
      }

      String painterRegion = switch(axis) {
         case "x" -> ChartFormatConstants.BOTTOM_X_AXIS;
         case "x2" -> ChartFormatConstants.TOP_X_AXIS;
         case "y" -> ChartFormatConstants.LEFT_Y_AXIS;
         default -> ChartFormatConstants.RIGHT_Y_AXIS;
      };
      String column = r.field();

      if(column == null || column.isBlank()) {
         ChartRef[] refs = axisRefs(chart, axis);

         if(refs == null || refs.length == 0) {
            // Bug #81591: a candle's prices and a Gantt's start/end stand in for an empty shelf.
            refs = ChartRegionResolver.engineAxisRefs(chart.getVSChartInfo(), axis);
         }

         if(refs.length == 0) {
            throw new IllegalArgumentException(
               tool + ": chart '" + r.assembly() + "' has no field on the " + axis +
               " axis, so there are no axis labels to format.");
         }

         column = pickAxisRef(tool, r.assembly(), axis, refs).getFullName();
      }
      else {
         ChartRef[] refs = axisRefs(chart, axis);

         if(refs == null || refs.length == 0) {
            refs = ChartRegionResolver.engineAxisRefs(chart.getVSChartInfo(), axis);
         }

         requireFieldOnAxis(tool, r.assembly(), axis, column, refs);
         checkAxisSide(tool, axis, column, refs);
      }

      return new ChartRegion(painterRegion, column, index);
   }

   /** A legend region write needs a rendered legend (and, for content, an in-range index). */
   private static void requireLegendForRegion(RuntimeViewsheet rvs, ChartRegionFormatRequest r,
                                              ChartRegion region)
   {
      boolean title = ChartFormatConstants.LEGEND_TITLE.equals(region.painterRegion());

      if(!title && !ChartFormatConstants.LEGEND_CONTENT.equals(region.painterRegion())) {
         return;
      }

      ChartVSAssembly chart = (ChartVSAssembly) rvs.getViewsheet().getAssembly(r.assembly());
      requireRenderedLegend(rvs, chart, r.assembly(), "set_chart_region_format",
                            "region '" + (title ? "legend_title" : "legend_content") + "'",
                            title ? null : region.index());
   }

   /**
    * Why an axis that {@code list_chart_elements} reports cannot be formatted: the engine drew it
    * (a percent scale such as a Pareto chart's, or a date comparison) and no field is bound to it.
    */
   private static String engineDrawnAxisReason(String axis) {
      return "has a " + axis + " axis, but it is drawn by the engine (for example a percent " +
         "scale or a date comparison) and no field is bound to it, so it has no " + axis +
         " axis labels or title to format.";
   }

   private static boolean isSecondaryY(ChartRef ref) {
      return ref instanceof ChartAggregateRef agg && agg.isSecondaryY();
   }

   /**
    * The default field for an axis. The painter picks the axis descriptor from the field, not from
    * the requested side, so y2 must land on a secondary-Y measure and y on a primary one; otherwise
    * the write would silently format the other axis.
    */
   private static ChartRef[] axisRefs(ChartVSAssembly chart, String axis) {
      VSChartInfo info = chart.getVSChartInfo();
      return axis.startsWith("x") ? info.getRTXFields() : info.getRTYFields();
   }

   private static ChartRef pickAxisRef(String tool, String assembly, String axis, ChartRef[] refs) {
      boolean secondary = axis.endsWith("2");

      for(int i = 0; i < refs.length; i++) {
         ChartRef ref = refs[secondary ? refs.length - 1 - i : i];

         if(isSecondaryY(ref) == secondary) {
            return ref;
         }
      }

      throw new IllegalArgumentException(
         tool + ": chart '" + assembly + "' renders no " + axis + " axis" +
         (secondary ? " (no measure is on the secondary axis)" : " (every measure is on the " +
          "secondary axis; use axis '" + axis + "2')") + ".");
   }

   /**
    * Bug #82138: a field that is not on the named axis was stored under that name and never drawn,
    * while the read-back by the same name reported it applied. Refuse it, naming the axis fields.
    */
   private static void requireFieldOnAxis(String tool, String assembly, String axis, String field,
                                          ChartRef[] refs)
   {
      if(refs == null) {
         return;
      }

      if(Arrays.stream(refs).anyMatch(ref -> field.equals(ref.getFullName()))) {
         return;
      }

      String fields = Arrays.stream(refs).map(ChartRef::getFullName)
         .collect(java.util.stream.Collectors.joining(", "));
      throw new IllegalArgumentException(
         tool + ": field '" + field + "' is not on the " + axis + " axis of chart '" + assembly +
         "'" + (fields.isEmpty() ? "" : " (its fields: " + fields + ")") +
         ", so it has no " + axis + " axis labels to format. Name one of the axis fields, or " +
         "omit 'field' for the first one.");
   }

   private static void checkAxisSide(String tool, String axis, String field, ChartRef[] refs)
   {
      if(refs == null) {
         return;
      }

      boolean secondary = axis.endsWith("2");

      for(ChartRef ref : refs) {
         if(field.equals(ref.getFullName()) && isSecondaryY(ref) != secondary) {
            throw new IllegalArgumentException(
               tool + ": field '" + field + "' is " + (secondary ? "not " : "") +
               "on the secondary axis, so it has no " + axis + " axis labels.");
         }
      }
   }

   public ChartRegionFormatResult getChartRegionFormat(String sessionToken, Principal user,
                                                       ChartRegionFormatRequest request)
      throws Exception
   {
      RuntimeViewsheet rvs = sessions.resolve(sessionToken, user);
      ChartRegion region = resolveChartRegion(rvs, request);
      VSObjectFormatInfoModel model = painter.getChartRegionFormatModel(
         rvs.getID(), user, request.assembly(), region.painterRegion(), region.index(),
         region.column(), false);
      return new ChartRegionFormatResult(
         model, List.of(),
         model == null ? null : definedRegionKeys(rvs.getID(), user, request.assembly(),
                                                  region.painterRegion(), region.index(),
                                                  region.column(), false));
   }

   /**
    * The keys the user stored on a chart text region (see {@code
    * FormatPainterService#getChartRegionDefinedKeys}), or null when the painter has no answer, so
    * the read still answers and the caller falls back to the effective values.
    */
   private List<String> definedRegionKeys(String runtimeId, Principal user, String assembly,
                                          String painterRegion, int index, String column,
                                          boolean ignoreTextField)
      throws Exception
   {
      return painter.getChartRegionDefinedKeys(runtimeId, user, assembly, painterRegion, index,
                                               column, ignoreTextField);
   }

   public ChartRegionFormatResult setChartRegionFormat(String sessionToken, Principal user,
                                                       ChartRegionFormatRequest request,
                                                       String linkUri)
      throws Exception
   {
      if(request.format() == null && !request.reset()) {
         throw new IllegalArgumentException(
            "set_chart_region_format requires 'format' unless 'reset' is true.");
      }

      Set<String> warnings = new LinkedHashSet<>();
      List<String> sessionWarnings = sessions.mutate(sessionToken, user, (rvs, runtimeId,
                                                                          dispatcher) -> {
         ChartRegion region = resolveChartRegion(rvs, request);
         requireLegendForRegion(rvs, request, region);
         FormatVSObjectEvent event = new FormatVSObjectEvent();
         VSObjectFormatInfoModel model = request.format();
         event.setFormat(model == null ? new VSObjectFormatInfoModel() : model);
         event.setReset(request.reset());

         // The painter writes a key only when it differs from the original format; a blank
         // original carries defaults (backgroundAlpha 100), so a sent value equal to the
         // default would be skipped as "no change". Perturb each sent key, as set_format does.
         if(!request.reset() && model != null && request.formatKeys() != null) {
            event.setOrigFormat(perturbedOrig(model, request.formatKeys(), false));
         }

         event.setObjects(new String[0]);
         event.setCharts(new String[]{ request.assembly() });
         event.setRegions(new String[]{ region.painterRegion() });
         event.setColumnNames(new String[][]{ { region.column() == null ? "" : region.column() } });
         event.setIndexes(new int[][]{ { region.index() } });
         CoreTool.clearUserMessage();

         try {
            painter.setFormat(runtimeId, event, user, dispatcher, linkUri);
         }
         finally {
            drainUserMessages(warnings);
         }
      });

      if(sessionWarnings != null) {
         warnings.addAll(sessionWarnings);
      }

      RuntimeViewsheet rvs = sessions.resolve(sessionToken, user);
      ChartRegion region = resolveChartRegion(rvs, request);
      VSObjectFormatInfoModel after = painter.getChartRegionFormatModel(
         rvs.getID(), user, request.assembly(), region.painterRegion(), region.index(),
         region.column(), false);
      return new ChartRegionFormatResult(after, new ArrayList<>(warnings));
   }

   /**
    * One part of a {@link #copyFormat} call: the body of an existing {@code set_format}
    * ({@code kind} "format") or {@code set_chart_region_format} ({@code kind} "region") request.
    */
   public record FormatCopyPart(String kind, FormatRequest format, ChartRegionFormatRequest region)
   {
   }

   /** The parts of a Format Painter copy, in the order they are applied. */
   public record FormatCopyRequest(List<FormatCopyPart> parts) {
   }

   /**
    * What one part did.
    *
    * @param ok       false when the part was refused or failed; nothing else is rolled back
    * @param error    the refusal or failure message when {@code ok} is false, else null
    * @param warnings the warnings that part's own route reports
    */
   public record FormatCopyPartResult(String kind, boolean ok, String error, List<String> warnings)
   {
   }

   /**
    * @param parts     one entry per requested part, in request order
    * @param undoSteps how many undo steps the whole copy added: 1 when any part was applied
    * @param warnings  call-level warnings (the paired browser was not refreshed)
    */
   public record FormatCopyResult(List<FormatCopyPartResult> parts, int undoSteps,
                                  List<String> warnings)
   {
   }

   /** The most parts one copy may carry. */
   static final int MAX_COPY_PARTS = 500;

   /**
    * Applies several format writes as ONE undo step (Bug #82419, the Format Painter): every part
    * goes through the same {@link #setFormat} / {@link #setChartRegionFormat} a single write
    * does, so each part's validation, refusals and warnings are unchanged, but the session adds a
    * single checkpoint and does a single refresh for the lot ({@link
    * ViewsheetSessionService#batch}). A part that is refused or fails is reported and the rest
    * still run; nothing is rolled back, and the one checkpoint covers whatever was applied.
    */
   public FormatCopyResult copyFormat(String sessionToken, Principal user,
                                      FormatCopyRequest request, String linkUri)
      throws Exception
   {
      if(request == null || request.parts() == null || request.parts().isEmpty()) {
         throw new IllegalArgumentException(
            "format/copy requires 'parts' with at least one part.");
      }

      if(request.parts().size() > MAX_COPY_PARTS) {
         throw new IllegalArgumentException(
            "format/copy takes at most " + MAX_COPY_PARTS + " parts; got " +
            request.parts().size() + ".");
      }

      for(int i = 0; i < request.parts().size(); i++) {
         FormatCopyPart part = request.parts().get(i);
         String where = "format/copy parts[" + i + "]";

         if(part == null || part.kind() == null) {
            throw new IllegalArgumentException(
               where + " needs a 'kind': \"format\" (with 'format') or \"region\" (with 'region').");
         }

         if("format".equals(part.kind())) {
            if(part.format() == null) {
               throw new IllegalArgumentException(
                  where + ": kind \"format\" requires 'format', a set_format request body.");
            }
         }
         else if("region".equals(part.kind())) {
            if(part.region() == null) {
               throw new IllegalArgumentException(
                  where + ": kind \"region\" requires 'region', a set_chart_region_format " +
                  "request body.");
            }
         }
         else {
            throw new IllegalArgumentException(
               where + ": unknown kind '" + part.kind() + "'; use \"format\" or \"region\".");
         }
      }

      List<FormatCopyPartResult> results = new ArrayList<>();
      ViewsheetSessionService.BatchResult<Void> batch = sessions.batch(
         sessionToken, user, () -> {
            for(FormatCopyPart part : request.parts()) {
               try {
                  List<String> warnings = "format".equals(part.kind()) ?
                     setFormat(sessionToken, user, part.format(), linkUri).warnings() :
                     setChartRegionFormat(sessionToken, user, part.region(), linkUri).warnings();
                  results.add(new FormatCopyPartResult(
                     part.kind(), true, null, warnings == null ? List.of() : warnings));
               }
               catch(IllegalArgumentException | IllegalStateException |
                     CommandErrorException e)
               {
                  results.add(new FormatCopyPartResult(part.kind(), false, e.getMessage(),
                                                       List.of()));
               }
            }

            return null;
         });

      return new FormatCopyResult(
         results, batch.checkpoints(),
         batch.notDelivered() == null ? List.of() : List.of(batch.notDelivered()));
   }

   public FormatResult setFormat(String sessionToken, Principal user, FormatRequest request,
                                 String linkUri) throws Exception
   {
      String target = requireTarget(request.target());
      boolean sheet = VIEWSHEET.equals(target);

      if(sheet) {
         if(request.assemblies() != null && !request.assemblies().isEmpty()) {
            throw new IllegalArgumentException(
               "set_format: target 'viewsheet' formats the dashboard itself, so 'assemblies' " +
               "must be omitted or empty; got " + request.assemblies() + ". To format those " +
               "assemblies use target 'object'.");
         }
      }
      else if(request.assemblies() == null || request.assemblies().isEmpty()) {
         throw new IllegalArgumentException(
            "set_format requires 'assemblies' with at least one assembly name.");
      }

      if(request.format() == null && !request.reset()) {
         throw new IllegalArgumentException(
            "set_format requires 'format' unless 'reset' is true.");
      }

      requireLevelTarget(target, request.level());

      if(sheet) {
         requireSheetFormatKeys(request.formatKeys());
      }

      if("text".equals(target)) {
         if(request.assemblies().size() != 1) {
            throw new IllegalArgumentException(
               "set_format: target 'text' formats a single chart's aesthetic-bound field at a " +
               "time; got " + request.assemblies().size() + " assemblies.");
         }

         if(request.field() == null || request.field().isBlank()) {
            throw new IllegalArgumentException(
               "set_format: target 'text' requires 'field' — the column bound to the chart's " +
               "text aesthetic channel.");
         }
      }

      if("field".equals(target)) {
         return setFieldFormat(sessionToken, user, request);
      }

      if("object".equals(target) || "title".equals(target) || isCalendarTarget(target) ||
         isSelectionRegionTarget(target) || ACTIVE_TAB.equals(target) ||
         isChartRegionTarget(target) || OPTION_TEXT.equals(target) ||
         INPUT_LABEL_TARGET.equals(target))
      {
         requireKnownAssemblies(sessionToken, user, request.assemblies());
      }

      if(ACTIVE_TAB.equals(target)) {
         RuntimeViewsheet resolved = sessions.resolve(sessionToken, user);
         refuseActiveTabOnNonTab(resolved == null ? null : resolved.getViewsheet(),
                                 request.assemblies());
      }

      if(isCalendarTarget(target)) {
         RuntimeViewsheet resolved = sessions.resolve(sessionToken, user);
         refuseCalendarTargetOnNonCalendar(resolved == null ? null : resolved.getViewsheet(),
                                           request.assemblies(), target);
      }

      if(isChartRegionTarget(target)) {
         RuntimeViewsheet resolved = sessions.resolve(sessionToken, user);
         refuseChartRegionTargetOnNonChart(resolved == null ? null : resolved.getViewsheet(),
                                           request.assemblies(), target);

         if(AXIS_LABEL.equals(target)) {
            refuseAxisLabelWithoutAxis(resolved, request.assemblies());
         }

         if(AXIS_LABEL2.equals(target)) {
            refuseAxisLabel2WithoutSecondaryAxis(resolved, request.assemblies());
         }

         if(LEGEND_TITLE_TARGET.equals(target) || LEGEND_CONTENT_TARGET.equals(target)) {
            refuseLegendTargetWithoutLegend(resolved, request.assemblies(), target);
         }
      }

      if(OPTION_TEXT.equals(target)) {
         RuntimeViewsheet resolved = sessions.resolve(sessionToken, user);
         refuseOptionTextOnNonOption(resolved == null ? null : resolved.getViewsheet(),
                                     request.assemblies());
      }

      if(INPUT_LABEL_TARGET.equals(target)) {
         RuntimeViewsheet resolved = sessions.resolve(sessionToken, user);
         refuseInputLabelOnNonInput(resolved == null ? null : resolved.getViewsheet(),
                                    request.assemblies());
      }

      // Binding-only refusals run against a read-only resolve, before mutate: a refused request
      // then leaves no empty undo step, no write-revision bump and no Composer refresh behind.
      // A missing or unsupported assembly is skipped here and left to the existing error paths.
      boolean chartCheck = needsChartValueFormatCheck(request, target);
      boolean numericCheck = needsNumericCellCheck(request, target);

      boolean resetCheck = request.reset() && "data".equals(target);

      if(chartCheck || numericCheck || resetCheck) {
         RuntimeViewsheet resolved = sessions.resolve(sessionToken, user);
         Viewsheet viewsheet = resolved == null ? null : resolved.getViewsheet();

         if(viewsheet != null) {
            for(String name : request.assemblies()) {
               if(chartCheck) {
                  refuseValueFormatOnChart(viewsheet, name, target,
                                           request.format().getFormat());
               }

               if(numericCheck) {
                  // The band is a subset of the header region, so it is checked as that region.
                  refuseDateFormatOverNumericCells(viewsheet, name,
                                                   HEADER_ROW.equals(target) ? "header" : target,
                                                   request.format().getFormat());
               }

               if(resetCheck) {
                  refuseResetUnderObjectDateFormat(viewsheet, name, request.field());
               }
            }
         }
      }

      if("title".equals(target) || "text".equals(target)) {
         RuntimeViewsheet resolved = sessions.resolve(sessionToken, user);
         Viewsheet viewsheet = resolved == null ? null : resolved.getViewsheet();

         if("title".equals(target)) {
            refuseTitleOnUntitledAssemblies(viewsheet, request.assemblies());
         }
         else {
            refuseTextOnNonChart(viewsheet, request.assemblies().get(0));
         }
      }

      if("text".equals(target) || isChartRegionTarget(target)) {
         refuseOneAxisChartAlign(request, target);
      }

      Set<String> warnings = new LinkedHashSet<>();

      List<String> sessionWarnings = sessions.mutate(sessionToken, user, (rvs, runtimeId,
                                                                          dispatcher) -> {
         FormatVSObjectEvent event = new FormatVSObjectEvent();
         event.setFormat(request.format());
         event.setReset(request.reset());

         if("text".equals(target)) {
            // Routes through FormatPainterService's per-chart loop instead of the whole-object
            // path: a single named field on the chart's text aesthetic, all points (-1).
            event.setObjects(new String[0]);
            event.setCharts(request.assemblies().toArray(new String[0]));
            event.setRegions(new String[]{ ChartFormatConstants.TEXT });
            event.setColumnNames(new String[][]{ { request.field() } });
            event.setIndexes(new int[][]{ { -1 } });
         }
         else if(PLOT_LABEL.equals(target)) {
            // Unlike the other chart-region targets below, a data label's TextFormat is owned by
            // its bound measure, not by a chart-wide region descriptor -- route through the same
            // per-column mechanism "text" uses above (real columnNames + non-null indexes), one
            // entry per measure actually bound to the chart, instead of the "whole region, no
            // field" write those other targets use (bug 80443: that write lands in
            // PlotDescriptor's chart-wide fallback TextFormat, which the renderer only reads when
            // no measure is bound at all -- never our case here, hence a silent no-op).
            event.setObjects(new String[0]);
            String[] charts = request.assemblies().toArray(new String[0]);
            event.setCharts(charts);
            String[] regions = new String[charts.length];
            Arrays.fill(regions, ChartFormatConstants.PLOT_AREA);
            event.setRegions(regions);
            String[][] columnNames = new String[charts.length][];
            int[][] indexes = new int[charts.length][];

            for(int i = 0; i < charts.length; i++) {
               columnNames[i] = resolvePlotLabelColumnNames(rvs.getViewsheet(), charts[i]);
               int[] idx = new int[columnNames[i].length];

               for(int j = 0; j < idx.length; j++) {
                  idx[j] = j;
               }

               indexes[i] = idx;
            }

            event.setColumnNames(columnNames);
            event.setIndexes(indexes);
            // "for show-value text only, not text binding" -- see FormatVSObjectEvent.isValueText.
            // A data label always means the show-values text, never a chart's separately-bound
            // Text aesthetic field, even when one happens to also be bound.
            event.setValueText(true);
         }
         else if(isChartRegionTarget(target)) {
            // Same per-chart-region route as "text" above, but for a whole axis/legend region
            // rather than one aesthetic-bound field (plotLabel is handled separately above). A
            // dummy non-empty columnNames[i] keeps FormatPainterService's outer dispatch from
            // treating an axis region with no column name as "format the whole chart" (its bulk-
            // overwrite route); indexes[i] == null then makes setChartFormat's own single-shot
            // branch resolve "the whole region" itself (index 0, columnName null) instead of
            // one field.
            event.setObjects(new String[0]);
            String[] charts = request.assemblies().toArray(new String[0]);
            event.setCharts(charts);
            String[] regions = new String[charts.length];
            Arrays.fill(regions, chartRegionConstant(target));
            event.setRegions(regions);
            String[][] columnNames = new String[charts.length][];
            Arrays.fill(columnNames, new String[]{ "" });
            int[][] indexes = new int[charts.length][];

            if(LEGEND_CONTENT_TARGET.equals(target)) {
               // legendContent formats EVERY rendered legend, but a null indexes[i] only reaches
               // legend 0 (bug 81436: a size legend beside the colour legend stayed unchanged).
               // Address each rendered legend by index; a chart with 0-1 legends, or whose
               // legends cannot be measured, keeps the whole-region shape.
               for(int i = 0; i < charts.length; i++) {
                  int count = legendContentCount(rvs, charts[i]);

                  if(count > 1) {
                     indexes[i] = new int[count];
                     columnNames[i] = new String[count];

                     for(int j = 0; j < count; j++) {
                        indexes[i][j] = j;
                     }
                  }
               }
            }

            event.setColumnNames(columnNames);
            event.setIndexes(indexes);
         }
         else if(sheet) {
            // An empty object list is FormatPainterService's route to the viewsheet's own format.
            event.setObjects(new String[0]);
            event.setCharts(new String[0]);
         }
         else {
            event.setObjects(request.assemblies().toArray(new String[0]));
            // FormatPainterService iterates `event.getCharts().length` unguarded, so a null here
            // is an immediate NPE — every set_format call, format or reset alike, failed with a
            // 500. An empty array is the correct value for assembly-level formatting: the
            // chart-region branches that read getColumnNames()/getIndexes()/getRegions() all live
            // inside that loop, so they never execute for these requests.
            event.setCharts(new String[0]);

            // TITLEPATH is FormatPainterService's own per-assembly TableDataPath[] mechanism
            // (event.getData(), indexed 1:1 with event.getObjects()) — the same generic slot
            // every titled assembly (table, gauge, crosstab, chart, ...) already stores its own
            // title-bar format in, entirely separate from a chart's axis/legend descriptors.
            // Leaving data null (the default) falls through to a whole-OBJECT write, same as
            // before this parameter existed.
            if("title".equals(target)) {
               ArrayList<TableDataPath[]> data = new ArrayList<>();

               for(int i = 0; i < request.assemblies().size(); i++) {
                  data.add(new TableDataPath[]{ VSAssemblyInfo.TITLEPATH });
               }

               event.setData(data);
            }
            else if("data".equals(target)) {
               // Same event.getData() per-path mechanism as "title" above, but computed per
               // assembly instead of a single shared constant: a Crosstab/Table's per-cell
               // rendering discards an OBJECT-level non-foreground format write (e.g.
               // background) whenever any table style applies (VSFormatTableLens's "styled"
               // gate); a user-defined OBJECT foreground does win over the style. Writing
               // directly to each cell's own TableDataPath bypasses that gate entirely, the
               // same way a human dragging over data cells in the native UI already does
               // (FormatPainterService's paths != null branch, below).
               //
               // 'cellPath' is documented as dimension-MEMBER values (e.g. ["West","Y2024"]), but
               // every TableDataPath a Crosstab body cell can have is built from static header
               // names and shared by every cell at the same row/col nesting (bug 80443) -- the
               // per-TableDataPath write below cannot distinguish them. tryApplyCellPathHighlight
               // resolves a genuine member-value cellPath against the real rendered data and
               // formats just that one cell through a synthesized per-cell Highlight condition
               // instead; an assembly it handles is left out of this generic path-keyed write
               // entirely (both from 'remaining' and from 'data', kept index-aligned with it) so
               // it doesn't ALSO get the shared-band overwrite. An assembly it declines (not a
               // Crosstab, no 'field', or cellPath matches no rendered cell) falls through to
               // computeDataRegionPaths unchanged, which still throws its own existing refusals --
               // including the one genuine structural match this request can have, the
               // grand-total corner's singleton TableDataPath.
               List<String> cellPath = request.cellPath();
               boolean hasCellPath = cellPath != null && !cellPath.isEmpty();
               List<String> remaining = new ArrayList<>();
               ArrayList<TableDataPath[]> data = new ArrayList<>();

               for(String name : request.assemblies()) {
                  if(hasCellPath && tryApplyCellPathHighlight(rvs, name, request.field(), cellPath,
                                                              request.format(), request.reset()))
                  {
                     continue;
                  }

                  remaining.add(name);
                  data.add(requirePaths(computeDataRegionPaths(rvs, name, request.field(),
                                                                cellPath),
                                        name, "body"));
               }

               event.setObjects(remaining.toArray(new String[0]));
               event.setData(data);
            }
            else if("header".equals(target) || HEADER_ROW.equals(target)) {
               // headerRow narrows the header region to the Crosstab's header band, see
               // computeHeaderRegionPaths.
               // Same event.getData() per-path mechanism as "data" above, but computed over the
               // header-family paths that method deliberately excludes -- bug 76917: a Crosstab/
               // Table's HEADER/GROUP_HEADER/SUMMARY_HEADER cells had no route to a format write
               // that beats an active table style for every attribute but foreground
               // (computeDataRegionPaths excludes header paths by design).
               ArrayList<TableDataPath[]> data = new ArrayList<>();

               for(String name : request.assemblies()) {
                  data.add(requirePaths(
                     computeHeaderRegionPaths(rvs, name, request.field(),
                                              HEADER_ROW.equals(target)),
                     name, "header", request.field()));
               }

               event.setData(data);
            }
            else if(ACTIVE_TAB.equals(target)) {
               // Same event.getData() per-path mechanism as "title" above. A Tab keeps the format
               // of its selected tab under ACTIVE_TAB_PATH (the one the Composer's Format pane
               // writes for a selected "Active Tab" region), not under the object path.
               ArrayList<TableDataPath[]> data = new ArrayList<>();

               for(int i = 0; i < request.assemblies().size(); i++) {
                  data.add(new TableDataPath[]{ TabVSAssemblyInfo.ACTIVE_TAB_PATH });
               }

               event.setData(data);
            }
            else if(isCalendarTarget(target)) {
               // Same event.getData() per-path mechanism as "title" above. A Calendar keeps its
               // month/year header text and its date grid under their own paths, not under the
               // object path or the title-bar path; the grid path depends on the view mode.
               ArrayList<TableDataPath[]> data = new ArrayList<>();

               for(String name : request.assemblies()) {
                  data.add(new TableDataPath[]{ calendarPath(rvs, name, target) });
               }

               event.setData(data);
            }
            else if(isSelectionRegionTarget(target)) {
               // Same event.getData() per-path mechanism as "data"/"header" above: a Selection
               // List/Tree's item labels, measure text and measure bar each have their own
               // format path, the ones the Composer's Format pane writes for a selected region.
               ArrayList<TableDataPath[]> data = new ArrayList<>();

               for(String name : request.assemblies()) {
                  data.add(computeSelectionRegionPaths(rvs, name, target, request.level()));
               }

               event.setData(data);
            }
            else if(OPTION_TEXT.equals(target)) {
               // Same event.getData() per-path mechanism as "data"/"header" above, but a fixed
               // path rather than a computed one: a CheckBox/RadioButton's option labels all
               // render from this one shared detail-row format -- the same TableDataPath(-1,
               // DETAIL) shape a plain Table's "data" target and a Selection List's "cell"
               // target already write to.
               ArrayList<TableDataPath[]> data = new ArrayList<>();

               for(int i = 0; i < request.assemblies().size(); i++) {
                  data.add(new TableDataPath[]{ new TableDataPath(-1, TableDataPath.DETAIL) });
               }

               event.setData(data);
            }
            else if(INPUT_LABEL_TARGET.equals(target)) {
               // Same event.getData() per-path mechanism as "title" above. FormatPainterService
               // already has a dedicated INPUT_LABEL branch that writes to
               // InputVSAssemblyInfo.getLabelInfo() instead of the generic per-cell changeFormat
               // -- this just routes a target string to that existing path.
               ArrayList<TableDataPath[]> data = new ArrayList<>();

               for(int i = 0; i < request.assemblies().size(); i++) {
                  data.add(new TableDataPath[]{ new TableDataPath(-1, TableDataPath.INPUT_LABEL) });
               }

               event.setData(data);
            }
         }

         // Snapshot what was asked for before the painter runs: it can null the request's own
         // format in place (FormatPainterService.handleHeaderFormats), and that object is
         // request.format().
         Requested requested = Requested.of(request.format(), request.reset());

         // Stale messages from an earlier request on this pooled thread are not this call's.
         CoreTool.clearUserMessage();

         // event.getObjects() rather than request.assemblies(): for target "data", an assembly
         // tryApplyCellPathHighlight already handled is left out of both event.getObjects() and
         // event.getData() (see that branch above), and this list must stay index-aligned with
         // event.getData() the same way seededEvents itself pairs them -- every other target still
         // sets event.getObjects() to the full request.assemblies(), so this is a no-op for them.
         List<FormatVSObjectEvent> events =
            "text".equals(target) || isChartRegionTarget(target) ? List.of(event) :
            seededEvents(rvs, request.format(), request.reset(), request.formatKeys(),
                         sheet ? Arrays.asList((String) null) : Arrays.asList(event.getObjects()),
                         event.getData(), event);

         for(FormatVSObjectEvent part : events) {
            List<String> names = Arrays.asList(part.getObjects());
            Set<String> engineMessages = new LinkedHashSet<>();

            // Before the painter, which can null the request's own format in place.
            if(!"text".equals(target)) {
               warnSharedEdgeBorderColor(rvs, request.reset(), part.getFormat(),
                                         request.formatKeys(), names, part.getData(), warnings);
            }

            try {
               painter.setFormat(runtimeId, part, user, dispatcher, linkUri);
            }
            finally {
               drainUserMessages(engineMessages);
            }

            if("object".equals(target)) {
               dropUntrueStringColumnWarning(engineMessages, rvs, names, user);
            }

            warnings.addAll(engineMessages);

            if(sheet && !request.reset()) {
               readBackSheetBackground(rvs, request.format(), warnings);
            }

            if(requested != null && !"text".equals(target) && !sheet) {
               readBack(rvs, names, target, part, requested, warnings);
            }

            if(!"text".equals(target)) {
               warnBorderColorWithoutStyle(rvs, request.reset(), request.formatKeys(), names,
                                           part.getData(), warnings);
            }
         }

         // The painter re-executes each chart through the lifecycle, which swallows a script
         // failure (and uses up an armed one), so a failing chart reads as plain success unless
         // it is asked here. Only a chart this sandbox already saw fail can be reported: a
         // failure never recorded cannot be told from an empty chart once the painter consumed it.
         if(!sheet) {
            for(String name : request.assemblies()) {
               ChartRenderCheck.warnIfChartScriptFails(rvs, name, dispatcher);
            }
         }
      });

      if(sessionWarnings != null) {
         warnings.addAll(sessionWarnings);
      }

      return new FormatResult(new ArrayList<>(warnings));
   }

   private static final List<String> BORDER_SIDES = List.of("Top", "Left", "Bottom", "Right");
   private static final ObjectMapper COPY_MAPPER = new ObjectMapper()
      .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

   private record Unit(String assembly, TableDataPath[] paths) {
   }

   /**
    * What the painter would otherwise overwrite with the request's blank defaults: the assembly's
    * gauge fill / tab corner flags, the path's CSS class/id, the border sides and colours the
    * caller did not send (null when no border key was sent), and the path's current alignment
    * (null unless exactly one alignment axis was sent).
    */
   private record SeedKey(String valueFill, Boolean roundTop, Boolean roundBottom,
                          String cssClass, String cssId, List<String> border, Integer align)
   {
   }

   /** Exactly one of {@code halign}/{@code valign}: a write meant to change that axis alone. */
   private static boolean isOneAxis(AlignmentInfo align) {
      return align != null && (align.getHalign() == null) != (align.getValign() == null);
   }

   private static boolean styleSent(Set<String> keys, String side) {
      return keys.contains("border" + side + "Style") || keys.contains("border" + side + "Width");
   }

   private static boolean colorSent(Set<String> keys, String side) {
      return keys.contains("border" + side + "Color");
   }

   private static boolean anyBorderKeySent(Set<String> keys) {
      return BORDER_SIDES.stream().anyMatch(s -> styleSent(keys, s) || colorSent(keys, s));
   }

   /**
    * Bug #77044 items 3-5: {@code FormatPainterService} writes a property only when the request's
    * model differs from {@code event.getOrigFormat()}, and rewrites the whole border group, the
    * gauge fill, the tab corner flags and the CSS class/id from the model whenever it runs. A
    * request model that is blank except for the keys sent therefore (a) skipped any sent value
    * equal to the blank default (wrapText false, roundCorner 0, alpha 100, black), and (b) erased
    * every stored value the request did not carry. Each sent key group is therefore made to
    * differ in the original format, and the values the painter writes unconditionally are seeded
    * from what is stored. A request without {@code formatKeys} (built in Java), a reset, and a
    * text-region write keep the single legacy event.
    */
   private List<FormatVSObjectEvent> seededEvents(RuntimeViewsheet rvs,
                                                  VSObjectFormatInfoModel format, boolean reset,
                                                  Set<String> keys, List<String> assemblies,
                                                  List<TableDataPath[]> data,
                                                  FormatVSObjectEvent base)
   {
      if(format == null || reset || keys == null) {
         return List.of(base);
      }

      Viewsheet viewsheet = rvs == null ? null : rvs.getViewsheet();
      boolean border = anyBorderKeySent(keys);
      boolean oneAxis = keys.contains("align") && isOneAxis(format.getAlign());
      Map<SeedKey, List<Unit>> groups = new LinkedHashMap<>();

      for(int i = 0; i < assemblies.size(); i++) {
         String name = assemblies.get(i);
         VSAssembly assembly = viewsheet == null || name == null ? null :
            viewsheet.getAssembly(name);
         VSAssemblyInfo info = name == null && viewsheet != null ? viewsheet.getVSAssemblyInfo() :
            assembly == null ? null : assembly.getVSAssemblyInfo();
         TableDataPath[] paths = data != null && data.size() > i ? data.get(i) : null;

         if(paths == null || paths.length == 0) {
            groups.computeIfAbsent(
               seedKey(info, VSAssemblyInfo.OBJECTPATH, keys, border, oneAxis),
               k -> new ArrayList<>()).add(new Unit(name, null));
            continue;
         }

         Map<SeedKey, List<TableDataPath>> byKey = new LinkedHashMap<>();

         for(TableDataPath path : paths) {
            byKey.computeIfAbsent(seedKey(info, path, keys, border, oneAxis),
                                  k -> new ArrayList<>())
               .add(path);
         }

         byKey.forEach((key, list) -> groups.computeIfAbsent(key, k -> new ArrayList<>())
            .add(new Unit(name, list.toArray(new TableDataPath[0]))));
      }

      boolean copy = groups.size() > 1;
      List<FormatVSObjectEvent> events = new ArrayList<>();

      for(Map.Entry<SeedKey, List<Unit>> group : groups.entrySet()) {
         VSObjectFormatInfoModel model = copy ? copyModel(format) : format;
         applySeed(model, group.getKey(), keys);

         FormatVSObjectEvent event = new FormatVSObjectEvent();
         event.setFormat(model);
         event.setOrigFormat(perturbedOrig(model, keys, border));
         event.setReset(false);
         // A null name is the viewsheet itself, which the painter reaches through an empty list.
         event.setObjects(group.getValue().stream().map(Unit::assembly).filter(Objects::nonNull)
                             .toArray(String[]::new));
         event.setCharts(new String[0]);

         if(data != null) {
            ArrayList<TableDataPath[]> paths = new ArrayList<>();
            group.getValue().forEach(unit -> paths.add(unit.paths()));
            event.setData(paths);
         }

         events.add(event);
      }

      return events;
   }

   private static SeedKey seedKey(VSAssemblyInfo info, TableDataPath path, Set<String> keys,
                                  boolean border, boolean oneAxis)
   {
      String valueFill = null;
      Boolean roundTop = null;
      Boolean roundBottom = null;
      String cssClass = null;
      String cssId = null;
      List<String> borderSeed = null;

      if(info instanceof GaugeVSAssemblyInfo gauge) {
         valueFill = gauge.getValueFillColorValue();
      }

      if(info instanceof TabVSAssemblyInfo tab) {
         roundTop = tab.isRoundTopCornersOnly();
         roundBottom = tab.isRoundBottomCornersOnly();
      }

      FormatInfo formatInfo = info == null ? null : info.getFormatInfo();

      if(formatInfo != null) {
         // The same lookup the painter makes, so the seed is what its CSS comparison will see.
         VSCompositeFormat composite = formatInfo.getFormat(path, false);

         if(composite != null) {
            cssClass = composite.getCSSFormat().getCSSClass();
            cssId = composite.getCSSFormat().getCSSID();
         }

         if(border) {
            // The user-defined layer only: seeding the effective (CSS/inherited) borders would pin
            // them as explicit. A path whose borders come from CSS has no user layer, so its
            // unsent sides are written as no border, as the Composer does for a hand-set side.
            VSCompositeFormat stored = formatInfo.getFormat(path);
            VSFormat user = stored == null ? null : stored.getUserDefinedFormat();
            Insets insets = user == null ? null : user.getBordersValue();
            BorderColors colors = user == null ? null : user.getBorderColorsValue();
            String[] seed = new String[8];
            // Bug #79096: with no user layer the painter turns every unsent style side into 0
            // (forced none). On a table-region cell, -1 is FormatTableLens.mergeLineStyle's "use
            // the default" marker, so seeding it leaves those sides on the table's own grid.
            // A colour-only write sends no style, so it keeps storing no borders (nothing drawn).
            boolean useDefault = insets == null && isTableCellPath(info, path) &&
               BORDER_SIDES.stream().anyMatch(s -> styleSent(keys, s));

            for(int i = 0; i < 4; i++) {
               String side = BORDER_SIDES.get(i);

               if(insets != null && !styleSent(keys, side)) {
                  seed[i] = String.valueOf(switch(i) {
                     case 0 -> insets.top;
                     case 1 -> insets.left;
                     case 2 -> insets.bottom;
                     default -> insets.right;
                  });
               }
               else if(useDefault && !styleSent(keys, side)) {
                  seed[i] = "-1";
               }

               Color color = colors == null || colorSent(keys, side) ? null : switch(i) {
                  case 0 -> colors.topColor;
                  case 1 -> colors.leftColor;
                  case 2 -> colors.bottomColor;
                  default -> colors.rightColor;
               };

               seed[4 + i] = color == null ? null : "#" + Tool.colorToHTMLString(color);
            }

            borderSeed = Arrays.asList(seed);
         }
      }

      Integer alignSeed = null;

      if(oneAxis) {
         // Bug #80935: the painter stores the alignment as one int, so a model carrying one axis
         // clears the other. Unlike the borders above, this seeds the effective alignment rather
         // than the user layer: the write stores the whole int as user-defined either way, so an
         // inherited (default/CSS) axis left out of the seed would be lost too. The effective
         // value is also what the Composer's own alignment pane sends back for the axis it did not
         // change (FormatPainterService.getFormat reads the same composite).
         VSCompositeFormat current = alignmentFormat(info, path);
         alignSeed = current == null ? 0 : current.getAlignment();
      }

      return new SeedKey(valueFill, roundTop, roundBottom, cssClass, cssId, borderSeed,
                         alignSeed);
   }

   /**
    * The format the painter reads and writes this path's alignment in: an input's label lives in
    * its {@code LabelInfo}, every other path in the assembly's {@code FormatInfo}.
    */
   private static VSCompositeFormat alignmentFormat(VSAssemblyInfo info, TableDataPath path) {
      if(path != null && path.getType() == TableDataPath.INPUT_LABEL &&
         info instanceof InputVSAssemblyInfo input)
      {
         return input.getLabelInfo() == null ? null : input.getLabelInfo().getLabelFormat();
      }

      FormatInfo formatInfo = info == null ? null : info.getFormatInfo();
      return formatInfo == null ? null : formatInfo.getFormat(path, false);
   }

   /**
    * True for a cell path of a table, crosstab or calc table: the assemblies whose borders are
    * resolved by {@code FormatTableLens}, the only renderer that understands a -1 side. The
    * object and title paths are drawn directly and have no such default.
    */
   private static boolean isTableCellPath(VSAssemblyInfo info, TableDataPath path) {
      return info instanceof TableDataVSAssemblyInfo && path != null &&
         !VSAssemblyInfo.OBJECTPATH.equals(path) && !VSAssemblyInfo.TITLEPATH.equals(path);
   }

   private static void applySeed(VSObjectFormatInfoModel model, SeedKey seed, Set<String> keys) {
      if(!keys.contains("valueFillColor")) {
         model.setValueFillColor(seed.valueFill());
      }

      if(seed.roundTop() != null && !keys.contains("roundTopCornersOnly")) {
         model.setRoundTopCornersOnly(seed.roundTop());
      }

      if(seed.roundBottom() != null && !keys.contains("roundBottomCornersOnly")) {
         model.setRoundBottomCornersOnly(seed.roundBottom());
      }

      if(!keys.contains("cssClass")) {
         model.setCssClass(seed.cssClass());
      }

      if(!keys.contains("cssID")) {
         model.setCssID(seed.cssId());
      }

      if(seed.align() != null) {
         // A fresh AlignmentInfo: with one seed group the model is the request's own object.
         AlignmentInfo sent = model.getAlign();
         AlignmentInfo current = new AlignmentInfo(seed.align());
         AlignmentInfo filled = new AlignmentInfo();
         filled.setHalign(sent.getHalign() != null ? sent.getHalign() : current.getHalign());
         filled.setValign(sent.getValign() != null ? sent.getValign() : current.getValign());
         model.setAlign(filled);
      }

      List<String> border = seed.border();

      if(border == null) {
         return;
      }

      if(border.get(0) != null) {
         model.setBorderTopStyle(border.get(0));
      }

      if(border.get(1) != null) {
         model.setBorderLeftStyle(border.get(1));
      }

      if(border.get(2) != null) {
         model.setBorderBottomStyle(border.get(2));
      }

      if(border.get(3) != null) {
         model.setBorderRightStyle(border.get(3));
      }

      if(border.get(4) != null) {
         model.setBorderTopColor(border.get(4));
      }

      if(border.get(5) != null) {
         model.setBorderLeftColor(border.get(5));
      }

      if(border.get(6) != null) {
         model.setBorderBottomColor(border.get(6));
      }

      if(border.get(7) != null) {
         model.setBorderRightColor(border.get(7));
      }
   }

   private static VSObjectFormatInfoModel copyModel(VSObjectFormatInfoModel model) {
      return COPY_MAPPER.convertValue(model, VSObjectFormatInfoModel.class);
   }

   /**
    * A blank original format with each sent key group made to differ from {@code model}, so the
    * painter writes it. Only the diff reads these values, except {@code format}, which
    * {@code FormatPainterService.isFormattedStringColumn} tests for null and is therefore left
    * null. Border colours are parsed by the painter, so only the four border styles are
    * perturbed.
    */
   private static VSObjectFormatInfoModel perturbedOrig(VSObjectFormatInfoModel model,
                                                        Set<String> keys, boolean border)
   {
      VSObjectFormatInfoModel orig = new VSObjectFormatInfoModel();

      if(keys.contains("color")) {
         orig.setColorType("\u0000");
      }

      if(keys.contains("backgroundColor")) {
         orig.setBackgroundColorType("\u0000");
      }

      if(keys.contains("backgroundAlpha")) {
         orig.setBackgroundAlpha(-1);
      }

      if(keys.contains("roundCorner")) {
         orig.setRoundCorner(-1);
      }

      if(keys.contains("wrapText")) {
         orig.setWrapText(!model.isWrapText());
      }

      if(keys.contains("align")) {
         int align = model.getAlign() == null ? 0 : model.getAlign().toAlign();

         for(int candidate : new int[]{ StyleConstants.H_LEFT, StyleConstants.H_CENTER,
                                        StyleConstants.H_RIGHT })
         {
            AlignmentInfo sentinel = new AlignmentInfo(candidate);

            if(sentinel.toAlign() != align) {
               orig.setAlign(sentinel);
               break;
            }
         }
      }

      // font stays null: a sent font is non-null. FontInfo.equals ignores the caps/shadow/
      // sub/superscript flags and FontInfo.toFont does not write them, so the two must change
      // together if those flags are ever supported.

      if(keys.contains("format") || keys.contains("formatSpec") || keys.contains("dateSpec") ||
         keys.contains("durationPadZeros"))
      {
         orig.setFormatSpec("\u0000");
         orig.setDateSpec("\u0000");
      }

      if(border) {
         orig.setBorderTopStyle("-1");
         orig.setBorderLeftStyle("-1");
         orig.setBorderBottomStyle("-1");
         orig.setBorderRightStyle("-1");
      }

      return orig;
   }

   /**
    * Bug #77044 item 7: a border colour sent with no style, on an assembly that has no border on
    * any side, is stored but draws nothing; say so rather than report a silent success.
    */
   private static void warnBorderColorWithoutStyle(RuntimeViewsheet rvs, boolean reset,
                                                   Set<String> keys, List<String> names,
                                                   List<TableDataPath[]> data,
                                                   Set<String> warnings)
   {
      if(reset || keys == null || rvs == null || rvs.getViewsheet() == null) {
         return;
      }

      boolean color = BORDER_SIDES.stream().anyMatch(s -> colorSent(keys, s));
      boolean style = BORDER_SIDES.stream().anyMatch(s -> styleSent(keys, s));

      if(!color || style) {
         return;
      }

      for(int i = 0; i < names.size(); i++) {
         VSAssembly assembly = rvs.getViewsheet().getAssembly(names.get(i));
         VSAssemblyInfo info = assembly == null ? null : assembly.getVSAssemblyInfo();
         FormatInfo formatInfo = info == null ? null : info.getFormatInfo();

         if(formatInfo == null) {
            continue;
         }

         TableDataPath[] paths = data != null && data.size() > i && data.get(i) != null ?
            data.get(i) : new TableDataPath[]{ VSAssemblyInfo.OBJECTPATH };
         boolean drawn = false;

         for(TableDataPath path : paths) {
            VSCompositeFormat stored = formatInfo.getFormat(path);
            VSFormat user = stored == null ? null : stored.getUserDefinedFormat();
            Insets insets = user == null ? null : user.getBordersValue();

            if(insets != null &&
               (insets.top != 0 || insets.left != 0 || insets.bottom != 0 || insets.right != 0))
            {
               drawn = true;
            }
         }

         if(!drawn) {
            warnings.add(
               "set_format: border colour set on '" + names.get(i) + "' but no side has a " +
               "border style, so nothing is drawn yet; also set borderTopStyle/" +
               "borderLeftStyle/borderBottomStyle/borderRightStyle to show it.");
         }
      }
   }

   private static final int DEFAULT_BORDER_RGB = new Color(0xDADADA).getRGB();

   /**
    * Bug #79096: on a table cell, an edge is shared with the adjacent cell and
    * {@code FormatTableLens.mergeLineColor} draws it in the lighter (larger signed rgb) of the two
    * border colours, so a colour darker than the default grid colour may be hidden by the
    * neighbour's default. Said once per call, naming the sides and colours sent.
    */
   private static void warnSharedEdgeBorderColor(RuntimeViewsheet rvs, boolean reset,
                                                 VSObjectFormatInfoModel format, Set<String> keys,
                                                 List<String> names, List<TableDataPath[]> data,
                                                 Collection<String> warnings)
   {
      if(reset || keys == null || format == null || rvs == null || rvs.getViewsheet() == null ||
         data == null)
      {
         return;
      }

      boolean table = false;

      for(int i = 0; i < names.size() && !table; i++) {
         VSAssembly assembly = rvs.getViewsheet().getAssembly(names.get(i));
         VSAssemblyInfo info = assembly == null ? null : assembly.getVSAssemblyInfo();
         TableDataPath[] paths = data.size() > i ? data.get(i) : null;

         if(paths != null) {
            table = Arrays.stream(paths).anyMatch(p -> isTableCellPath(info, p));
         }
      }

      if(!table) {
         return;
      }

      List<String> dark = new ArrayList<>();

      for(String side : BORDER_SIDES) {
         if(!colorSent(keys, side)) {
            continue;
         }

         String hex = switch(side) {
            case "Top" -> format.getBorderTopColor();
            case "Left" -> format.getBorderLeftColor();
            case "Bottom" -> format.getBorderBottomColor();
            default -> format.getBorderRightColor();
         };
         Color color = parseHexColor(hex);

         if(color != null && color.getRGB() < DEFAULT_BORDER_RGB) {
            dark.add(side.toLowerCase() + " border colour " + hex);
         }
      }

      if(!dark.isEmpty()) {
         warnings.add(
            "The " + String.join(", ", dark) + " may not show: it sits on an edge shared with " +
            "the adjacent cell, and StyleBI draws a shared edge in the lighter of the two " +
            "border colours (the default grid colour is #dadada). To make it show, set the " +
            "adjacent cell's facing border to the same colour; if that cell expands into " +
            "several rows, every row it covers changes.");
      }
   }

   private static Color parseHexColor(String hex) {
      if(hex == null) {
         return null;
      }

      String h = hex.startsWith("#") ? hex.substring(1) : hex;

      try {
         return h.length() == 6 ? new Color(Integer.parseInt(h, 16)) : null;
      }
      catch(NumberFormatException e) {
         return null;
      }
   }

   /**
    * Bug #77597: a {@code data}/{@code header} write that found no cells is refused.
    * {@code FormatPainterService} treats an empty path list as "no paths" and falls through to a
    * whole-object write, so the request used to be applied to something else (headers included)
    * and reported as a success. The paths are empty when the assembly has no rendered rows, no
    * sandbox, or no table lens.
    */
   private static TableDataPath[] requirePaths(TableDataPath[] paths, String name,
                                               String region)
   {
      return requirePaths(paths, name, region, null);
   }

   private static TableDataPath[] requirePaths(TableDataPath[] paths, String name,
                                               String region, String field)
   {
      if((paths == null || paths.length == 0) && field != null && !field.isBlank()) {
         throw new IllegalArgumentException(
            "set_format: could not find any " + region + " cells on '" + name + "' for field '" +
            field + "' to format (no rendered " + region + " cell of that field matched, or the " +
            "data could not be computed); the request was not applied as a whole-table format. " +
            "Render or refresh the viewsheet and try again, omit 'field' to format every " +
            region + " cell, or use target 'object'.");
      }

      if(paths == null || paths.length == 0) {
         throw new IllegalArgumentException(
            "set_format: could not find any " + region + " cells on '" + name + "' to format " +
            "(it has no rendered rows, or its data could not be computed); the request was not " +
            "applied as a whole-table format. Render or refresh the viewsheet and try again, " +
            "or use target 'object'.");
      }

      return paths;
   }

   /**
    * Bug #77597 review: the painter's "Format applied to a string column" warning is true for
    * an {@code object} write only when the table really has a string column.
    *
    * <p>{@code FormatPainterService.isFormattedStringColumn} tests the data type of the path
    * being written. For a whole-object write that path is {@code VSAssemblyInfo.OBJECTPATH},
    * whose data type is the {@code TableDataPath} constructor default, {@code string} -- not a
    * column's type -- so the painter raises it on every whole-object value format to a Table,
    * an all-numeric one included. The Composer shares that engine, so it is left unchanged and
    * the message is checked here instead: it is passed on only when one of the named Tables has
    * a visible string-typed column in its binding. {@code data}/{@code header} writes are not
    * filtered: their paths come from the lens and carry the real column type.
    */
   private static void dropUntrueStringColumnWarning(Set<String> messages, RuntimeViewsheet rvs,
                                                     List<String> assemblies, Principal user)
   {
      if(messages.isEmpty()) {
         return;
      }

      String warning = Catalog.getCatalog(user).getString("composer.stringColumnFormat");

      if(warning == null || !messages.contains(warning.trim()) ||
         hasVisibleStringColumn(rvs, assemblies))
      {
         return;
      }

      messages.remove(warning.trim());
   }

   /** Whether any named assembly is a Table whose binding has a visible string column. */
   private static boolean hasVisibleStringColumn(RuntimeViewsheet rvs, List<String> assemblies) {
      Viewsheet viewsheet = rvs == null ? null : rvs.getViewsheet();

      if(viewsheet == null) {
         return false;
      }

      for(String name : assemblies) {
         if(!(viewsheet.getAssembly(name) instanceof TableVSAssembly table) ||
            table.getColumnSelection() == null)
         {
            continue;
         }

         ColumnSelection columns = table.getColumnSelection();

         for(int i = 0; i < columns.getAttributeCount(); i++) {
            DataRef ref = columns.getAttribute(i);

            if(ref instanceof ColumnRef column && !column.isVisible()) {
               continue;
            }

            if(ref != null && XSchema.STRING.equals(ref.getDataType())) {
               return true;
            }
         }
      }

      return false;
   }

   /** Moves the Composer format engine's user messages (Tool.addUserMessage) into warnings. */
   private static void drainUserMessages(Set<String> warnings) {
      UserMessage message = CoreTool.getUserMessage();

      if(message != null && message.getMessage() != null) {
         message.getMessage().lines()
            .map(String::trim)
            .filter(line -> !line.isEmpty())
            .forEach(warnings::add);
      }
   }

   /**
    * The value format a caller asked for, captured before the painter runs.
    *
    * @param type       the format type as the painter stores it (CommaFormat is stored as
    *                   DecimalFormat, DurationFormat as its padding variant)
    * @param customDate the caller's pattern when it asked for a custom date pattern, else null
    */
   private record Requested(String type, String customDate) {
      static Requested of(VSObjectFormatInfoModel format, boolean reset) {
         if(reset || format == null || format.getFormat() == null ||
            format.getFormat().isEmpty())
         {
            return null;
         }

         String type = FormatInfoModel.getDurationFormat(format.getFormat(),
                                                         format.isDurationPadZeros());

         if(XConstants.COMMA_FORMAT.equals(type)) {
            type = XConstants.DECIMAL_FORMAT;
         }

         String spec = format.getFormatSpec();
         boolean customDate = XConstants.DATE_FORMAT.equals(type) &&
            CUSTOM_DATE_SPEC.equals(format.getDateSpec()) && spec != null && !spec.isEmpty();
         return new Requested(type, customDate ? spec : null);
      }
   }

   /**
    * Bug #77597: a safety net for silent drops. Reads each written path's stored user format
    * with the non-mutating {@link FormatInfo#getFormat(TableDataPath)} -- never
    * {@code getFormat(path, false)}, which rewrites path defaults in place -- and warns when a
    * written path holds no format of the requested type, or holds a requested custom date
    * pattern's type without the pattern (the #2 failure). Only the type is compared, plus that
    * one pattern check, so this cannot drift from the painter's own spec translations.
    */
   private static void readBack(RuntimeViewsheet rvs, List<String> assemblies, String target,
                                FormatVSObjectEvent event, Requested requested,
                                Set<String> warnings)
   {
      Viewsheet viewsheet = rvs == null ? null : rvs.getViewsheet();

      if(viewsheet == null) {
         return;
      }

      for(int i = 0; i < assemblies.size(); i++) {
         String name = assemblies.get(i);
         VSAssembly assembly = viewsheet.getAssembly(name);
         VSAssemblyInfo info = assembly == null ? null : assembly.getVSAssemblyInfo();
         FormatInfo formatInfo = info == null ? null : info.getFormatInfo();

         // An ID-mode selection tree has its non-object paths rewritten by the painter, so the
         // path written is not the path asked for.
         if(formatInfo == null || assembly instanceof SelectionTreeVSAssembly tree &&
            tree.isIDMode() && !"object".equals(target))
         {
            continue;
         }

         TableDataPath[] paths = "object".equals(target) ?
            new TableDataPath[]{ VSAssemblyInfo.OBJECTPATH } :
            event.getData() != null && event.getData().size() > i ? event.getData().get(i) : null;

         if(paths == null) {
            continue;
         }

         int missing = 0;
         int noPattern = 0;
         String stored = null;

         for(TableDataPath path : paths) {
            VSCompositeFormat format = path == null ? null : formatInfo.getFormat(path);
            VSFormat user = format == null ? null : format.getUserDefinedFormat();
            String type = user == null ? null : user.getFormatValue();

            if(!requested.type().equals(type)) {
               missing++;
               stored = type;
            }
            else if(requested.customDate() != null && user.getFormatExtentValue() == null) {
               noPattern++;
            }
         }

         if(missing > 0) {
            warnings.add(
               "set_format: requested " + requested.type() + " on '" + name + "', but " +
               missing + " of " + paths.length + " written " + regionName(target) +
               " path(s) stored " + (stored == null ? "no format" : stored) +
               "; those cells will not show it.");
         }

         if(noPattern > 0) {
            warnings.add(
               "set_format: requested DateFormat '" + requested.customDate() + "' on '" + name +
               "', but " + noPattern + " of " + paths.length + " written path(s) stored " +
               "DateFormat with no pattern; those cells will show the default yyyy-MM-dd.");
         }
      }
   }

   /**
    * Bug #77597: {@code target: "field"} -- one chart field's value format (number, date,
    * percent ...), wherever that field renders: its axis labels, legend, data labels and plot
    * slots. Written through the wizard's own field-format writer
    * ({@link VSWizardBindingHandler#applyFieldFormats}), the one route that reaches an axis's or
    * field's value format; a chart's whole-object format carries only font and colour to its
    * axes, so a number format sent there never rendered.
    *
    * <p>Every refusal that needs only the binding runs before {@code mutate}. {@code reset}
    * clears the field's user value format (a defined-null format), so its default renders again.
    * Same-type formulas (sum/max/min/first/last of one column) share one format key, and on a
    * chart that is not separated by measure the value axis is shared by its measures; both are
    * the wizard's behaviour and are reported as a warning where they apply.
    */
   private FormatResult setFieldFormat(String sessionToken, Principal user, FormatRequest request)
      throws Exception
   {
      if(request.assemblies().size() != 1) {
         throw new IllegalArgumentException(
            "set_format: target 'field' formats one chart field at a time; got " +
            request.assemblies().size() + " assemblies.");
      }

      String field = request.field();

      if(field == null || field.isBlank()) {
         throw new IllegalArgumentException(
            "set_format: target 'field' requires 'field' -- the chart field (as get_binding " +
            "reports it, e.g. \"Sum(Revenue)\") whose value format to set.");
      }

      if(request.formatKeys() != null) {
         List<String> unsupported = request.formatKeys().stream()
            .filter(key -> !FIELD_FORMAT_KEYS.contains(key))
            .toList();

         if(!unsupported.isEmpty()) {
            throw new IllegalArgumentException(
               "set_format: target 'field' sets only a field's value format (format, " +
               "formatSpec, dateSpec, durationPadZeros); " + quoted(unsupported) +
               (unsupported.size() == 1 ? " is" : " are") + " not applied there -- use target " +
               "'object' or 'text' for them.");
         }
      }

      VSFormat format = null;

      if(!request.reset()) {
         VSObjectFormatInfoModel model = request.format();

         if(model == null || model.getFormat() == null || model.getFormat().isBlank()) {
            throw new IllegalArgumentException(
               "set_format: target 'field' requires format.format (e.g. \"DecimalFormat\" " +
               "with a formatSpec), or reset: true to clear the field's value format.");
         }

         format = toFieldFormat(model);
      }

      String name = request.assemblies().get(0);
      RuntimeViewsheet resolved = sessions.resolve(sessionToken, user);
      Viewsheet viewsheet = resolved == null ? null : resolved.getViewsheet();
      VSAssembly assembly = viewsheet == null ? null : viewsheet.getAssembly(name);

      if(!(assembly instanceof ChartVSAssembly chart)) {
         throw new IllegalArgumentException(
            "set_format: target 'field' only applies to a chart; '" + name + "' is " +
            (assembly == null ? "not found" : assembly.getClass().getSimpleName()) + ".");
      }

      VSChartInfo chartInfo = chart.getVSChartInfo();
      List<ChartRef> refs = VSWizardBindingHandler.collectFormattableRefs(chartInfo);

      if(refs.stream().noneMatch(ref -> field.equals(ref.getFullName()))) {
         String bindable = refs.stream()
            .map(ChartRef::getFullName)
            .distinct()
            .sorted()
            .collect(Collectors.joining(", "));

         throw new IllegalArgumentException(
            "No such field(s) in this chart's binding: " + field +
            ". Bindable fields: " + (bindable.isEmpty() ? "(none)" : bindable));
      }

      if(format != null) {
         WizFormatChecks.checkFormatFitsFieldType(field, format, refs);
      }

      Set<String> warnings = new LinkedHashSet<>();
      String shared = sharedValueAxisWarning(chartInfo, refs, field, request.reset());

      if(shared != null) {
         warnings.add(shared);
      }

      String timeAxis = ganttTimeAxisWarning(chartInfo, field, request.reset());

      if(timeAxis != null) {
         warnings.add(timeAxis);
      }

      VSFormat toApply = request.reset() ? VSWizardBindingHandler.clearingFormat() : format;

      List<String> sessionWarnings = sessions.mutate(sessionToken, user, (rvs, runtimeId,
                                                                          dispatcher) -> {
         Viewsheet live = rvs == null ? null : rvs.getViewsheet();
         VSAssembly liveAssembly = live == null ? null : live.getAssembly(name);

         if(!(liveAssembly instanceof ChartVSAssembly liveChart)) {
            throw new IllegalArgumentException(
               "set_format: '" + name + "' is no longer a chart; nothing was formatted.");
         }

         // Never Map.of: a reset must be able to carry its value, and Map.of rejects nulls.
         Map<String, VSFormat> formats = new HashMap<>();
         formats.put(field, toApply);
         Set<String> unmatched;
         CoreTool.clearUserMessage();

         try {
            unmatched = bindingHandler.applyFieldFormats(rvs, liveChart, formats);
         }
         finally {
            drainUserMessages(warnings);
         }

         // The binding was checked before mutate; a human may have rebound the chart since.
         if(!unmatched.isEmpty()) {
            throw new IllegalArgumentException(
               "set_format: '" + field + "' is no longer bound to chart '" + name + "'; nothing " +
               "was formatted. Read the binding again and retry.");
         }

         // applyFieldFormats only clears the runtime chart info. The cached VGraphPair holds this
         // same VSChartInfo, so the sandbox's staleness check cannot see the in-place change:
         // clear the cached descriptor and graph explicitly, as WizAutoBindingService does after
         // the same call, or the next render serves the old axis.
         ((ChartVSAssemblyInfo) liveChart.getVSAssemblyInfo()).setRTChartDescriptor(null);
         Optional<ViewsheetSandbox> sandbox = rvs.getViewsheetSandbox();

         if(sandbox.isPresent()) {
            // clearRuntime also nulled every aesthetic ref's runtime data ref, which only
            // updateAssembly restores; without it a cached chart renders with no colour legend.
            sandbox.get().updateAssembly(liveChart.getAbsoluteName());
            sandbox.get().clearGraph(liveChart.getAbsoluteName());
         }
      });

      if(sessionWarnings != null) {
         warnings.addAll(sessionWarnings);
      }

      return new FormatResult(new ArrayList<>(warnings));
   }

   /**
    * The model as the wizard's field-format writer consumes it, with the same translations
    * {@code FormatPainterService.setUserFormat} makes: the duration padding folded into the type,
    * CommaFormat as DecimalFormat with {@code #,##0}, and a non-Custom {@code dateSpec} as the
    * pattern ({@link #parseFormat} has already derived {@code dateSpec}).
    */
   private static VSFormat toFieldFormat(VSObjectFormatInfoModel model) {
      String formatValue = FormatInfoModel.getDurationFormat(model.getFormat(),
                                                             model.isDurationPadZeros());
      String spec = model.getFormatSpec();

      if(XConstants.COMMA_FORMAT.equals(formatValue)) {
         formatValue = XConstants.DECIMAL_FORMAT;
         spec = "#,##0";
      }
      else if(XConstants.DATE_FORMAT.equals(formatValue) &&
         !CUSTOM_DATE_SPEC.equals(model.getDateSpec()))
      {
         spec = model.getDateSpec();
      }

      VSFormat format = new VSFormat();
      format.setFormatValue(formatValue);
      format.setFormatExtentValue(spec != null && !spec.isEmpty() ? spec : null);
      return format;
   }

   /**
    * On a chart that is not separated by measure (and is not a radar), every primary-axis
    * aggregate shares one value-axis descriptor, and every secondary-axis aggregate another
    * ({@code GraphUtil.getAxisDescriptor}). A field-scoped set or reset of one of them therefore
    * sets or clears that whole axis's format, including a format a human set through the
    * Composer's axis dialog. Returned as a warning naming the other measures; null otherwise.
    */
   private static String sharedValueAxisWarning(VSChartInfo info, List<ChartRef> refs,
                                                String field, boolean reset)
   {
      ChartRef ref = refs.stream()
         .filter(r -> field.equals(r.getFullName()))
         .findFirst()
         .orElse(null);

      if(!(ref instanceof ChartAggregateRef aggregate) || info instanceof RadarChartInfo ||
         info.isSeparatedGraph())
      {
         return null;
      }

      List<String> others = new ArrayList<>();

      for(ChartRef[] fields : List.of(info.getXFields(), info.getYFields())) {
         for(ChartRef other : fields) {
            if(other instanceof ChartAggregateRef otherAggregate &&
               otherAggregate.isSecondaryY() == aggregate.isSecondaryY() &&
               !field.equals(other.getFullName()) && !others.contains(other.getFullName()))
            {
               others.add(other.getFullName());
            }
         }
      }

      if(others.isEmpty()) {
         return null;
      }

      return "'" + field + "' shares its value axis with " + String.join(", ", others) +
         " on this chart (not separated by measure): this " + (reset ? "reset" : "set") +
         " applies to that whole axis's format.";
   }

   /**
    * A Gantt's start, end and milestone share one time axis drawn from the first bound of them, so
    * a format set on any of the three is that axis' label format. Says so, so a write to a field
    * that does not itself drive the axis is not mistaken for a per-field format.
    */
   private static String ganttTimeAxisWarning(VSChartInfo info, String field, boolean reset) {
      if(!(info instanceof GanttChartInfo gantt) || gantt.getTimeAxisField() == null) {
         return null;
      }

      ChartRef axisField = gantt.getTimeAxisField();

      for(ChartRef ref : new ChartRef[] { gantt.getStartField(), gantt.getEndField(),
                                          gantt.getMilestoneField() })
      {
         if(ref != null && field.equals(ref.getFullName())) {
            return "'" + field + "' is a Gantt date field: its format is the label format of the " +
               "chart's one time axis, which is drawn from '" + axisField.getFullName() + "' (the " +
               "first bound of start, end and milestone), so this " + (reset ? "reset" : "set") +
               " applies to the whole time axis.";
         }
      }

      return null;
   }

   private static String quoted(List<String> names) {
      return names.stream().map(n -> "'" + n + "'").collect(Collectors.joining(", "));
   }

   /** The format keys target 'field' applies; any other key would be dropped silently. */
   private static final Set<String> FIELD_FORMAT_KEYS =
      Set.of("format", "formatSpec", "dateSpec", "durationPadZeros");

   /**
    * Whether {@code request} sends a value format (number, date ...) to a chart's whole-object
    * or title format, which nothing renders values with.
    */
   private static boolean needsChartValueFormatCheck(FormatRequest request, String target) {
      return !request.reset() && request.format() != null &&
         request.format().getFormat() != null && !request.format().getFormat().isEmpty() &&
         ("object".equals(target) || "title".equals(target));
   }

   /**
    * Bug #77597: refuses a number/date format on a chart's {@code object} or {@code title}
    * target. {@code VGraphPair} is the only graph-side reader of a chart's OBJECT format and
    * copies only its font and colour into the axis and label formats, so such a write was stored
    * and never rendered -- the axis kept its default ticks while the call reported success. A
    * missing or non-chart assembly is left to the existing paths.
    */
   private static void refuseValueFormatOnChart(Viewsheet viewsheet, String name, String target,
                                                String formatType)
   {
      if(!(viewsheet.getAssembly(name) instanceof ChartVSAssembly)) {
         return;
      }

      throw new IllegalArgumentException(
         "set_format: a " + formatType + " on chart '" + name + "''s " + target + " format is " +
         "never used to format values -- a chart's whole-object format carries only font and " +
         "colour to its axes and labels. Use target 'field' with 'field' naming the axis or " +
         "legend field (e.g. \"Sum(Revenue)\") for its value format, or target 'text' for " +
         "data labels; send font/colour without 'format' to keep using target '" + target +
         "'.");
   }

   /**
    * Whether {@code request} writes a date/time format over a whole table region, where numeric
    * cells would inherit it. A {@code data}/{@code header} write scoped by {@code field} is an
    * explicit single-column choice (e.g. an epoch-millisecond column) and is not checked.
    */
   private static boolean needsNumericCellCheck(FormatRequest request, String target) {
      if(request.reset() || request.format() == null || request.format().getFormat() == null ||
         !CalcTableService.isDateLikeFormat(request.format().getFormat()))
      {
         return false;
      }

      boolean hasField = request.field() != null && !request.field().isBlank();
      return "object".equals(target) ||
         ("data".equals(target) || "header".equals(target) || HEADER_ROW.equals(target)) &&
         !hasField;
   }

   /**
    * Bug #77597: refuses a date/time format over a table region whose cells include numbers.
    *
    * <p>The table renderer hands such a format every cell of the region that has no format of
    * its own, whatever the column's type, and a {@code java.text.DateFormat} reads a
    * {@code Number} as epoch milliseconds -- so {@code Revenue = 3600} renders as
    * {@code 1970-01-01}. Types come from the binding only (no lens, no sandbox); a column whose
    * type is unknown never triggers a refusal.
    *
    * <ul>
    *    <li>Table: the visible columns, for {@code object} and {@code data}; never for
    *        {@code header} (header cells are strings). For {@code object} only, a column whose
    *        own {@code DETAIL} path already has a user format value is exempt, since it does
    *        not inherit the object format. A {@code data} write replaces that column's own
    *        format, so nothing is exempt there.</li>
    *    <li>Crosstab: dimensions (at their effective date level) and aggregates (their output
    *        type) for {@code object}; aggregates for {@code data}; dimensions for
    *        {@code header}. Measures are checked by type even if they carry their own format:
    *        a measure spans many cell paths, and proving all are covered needs the lens.</li>
    *    <li>Calc table, {@code object} only: the source columns its cells bind, typed from the
    *        source table. A cell's output type (e.g. a part-level grouping) is not modelled, so
    *        this fails open there.</li>
    * </ul>
    */
   private static void refuseDateFormatOverNumericCells(Viewsheet viewsheet, String name,
                                                        String target, String formatType)
   {
      VSAssembly assembly = viewsheet.getAssembly(name);

      if(!(assembly instanceof TableDataVSAssembly)) {
         return;
      }

      boolean object = "object".equals(target);
      List<String> numeric = new ArrayList<>();
      String advice;

      if(assembly instanceof CrosstabVSAssembly || assembly instanceof TableVSAssembly) {
         WizDateFormatOverNumeric.Scan scan =
            WizDateFormatOverNumeric.scan((TableDataVSAssembly) assembly, target);

         if(scan == null) {
            return;
         }

         numeric.addAll(scan.numeric());

         if(assembly instanceof CrosstabVSAssembly) {
            advice = !scan.numericDims().isEmpty() ?
               "The header region holds the numeric dimension(s) too, so target:\"header\" " +
               "would show the same dates; format this Crosstab in the Composer or with a " +
               "script, or group the date dimension at a full level (Year, Month, ...)." :
               (object ? "Use target:\"header\" to format the date dimension labels only, or " :
                "Use ") + "target:\"data\" with 'field' naming one date-valued measure. " +
               "Crosstab measures are checked by type even if they already have their own " +
               "format.";
         }
         else {
            List<String> dateColumns = scan.dateColumns();
            advice = "Format the date columns alone with target:\"data\" and 'field' naming " +
               "each" + (dateColumns.isEmpty() ? "" :
                         " (" + WizDateFormatOverNumeric.summarize(dateColumns) + ")") + "." +
               (object ? " Columns that already have their own number format are exempt; if " +
                "one of these does, under a different header, format the date column with " +
                "target:\"data\", field:... instead." : "");
         }
      }
      else if(assembly instanceof CalcTableVSAssembly calc && object) {
         ColumnSelection source = calcSourceColumns(viewsheet, calc);

         if(source == null) {
            return;
         }

         for(DataRef ref : calc.getBindingRefs()) {
            DataRef column = ref == null ? null : source.getAttribute(ref.getName());

            if(WizFormatChecks.isNumeric(column)) {
               numeric.add(ref.getName());
            }
         }

         advice = "Format the date cells alone with set_calc_cell_format.";
      }
      else {
         return;
      }

      if(numeric.isEmpty()) {
         return;
      }

      throw new IllegalArgumentException(
         "set_format: a " + formatType + " over the " + regionName(target) + " of '" + name +
         "' would render its numeric cells as dates (e.g. 1970-01-01): " +
         WizDateFormatOverNumeric.summarize(numeric) +
         ". The request was not applied. " + advice);
   }

   /**
    * Bug #79999: a {@code data} reset removes a column's own format, so under a whole-table
    * date/time format (which the set-time scan accepted because the column was exempt) the
    * column would start inheriting it and render its numbers as 1970-01-01 dates. Scans without
    * the own-format exemption, restricted to the reset field (every column when unscoped).
    */
   private static void refuseResetUnderObjectDateFormat(Viewsheet viewsheet, String name,
                                                        String field)
   {
      if(!(viewsheet.getAssembly(name) instanceof TableVSAssembly table)) {
         return;
      }

      String objectFormat = WizDateFormatOverNumeric.objectDateFormat(table.getVSAssemblyInfo());

      if(objectFormat == null) {
         return;
      }

      WizDateFormatOverNumeric.Scan scan = WizDateFormatOverNumeric.scan(table, "data");

      if(scan == null) {
         return;
      }

      boolean scoped = field != null && !field.isBlank();
      List<String> numeric = new ArrayList<>();

      for(String column : scan.numeric()) {
         if(!scoped || column.equalsIgnoreCase(field) || column.endsWith(":" + field) ||
            field.endsWith(":" + column))
         {
            numeric.add(column);
         }
      }

      if(numeric.isEmpty()) {
         return;
      }

      throw new IllegalArgumentException(
         "set_format: resetting the body cell format of '" + name + "' would make its numeric " +
         "cells inherit the whole-table " + objectFormat + " and render as dates (e.g. " +
         "1970-01-01): " + WizDateFormatOverNumeric.summarize(numeric) + ". The request was " +
         "not applied. Re-apply a numeric format to the column with target:\"data\" and " +
         "'field' instead of resetting it, or change the whole-table format first with " +
         "set_format target:\"object\" (reset:true, or a non-date format).");
   }

   private static String regionName(String target) {
      return "data".equals(target) ? "body cells" :
         "header".equals(target) ? "header cells" :
         HEADER_ROW.equals(target) ? "header row cells" :
         "cell".equals(target) ? "item label cells" :
         "measuretext".equals(target) ? "measure text" :
         "measurebar".equals(target) ? "measure bar" :
         MEASURE_BAR_NEGATIVE.equals(target) ? "negative measure bar" :
         CALENDAR_HEADER.equals(target) ? "calendar header" :
         CALENDAR_GRID.equals(target) ? "calendar grid" :
         ACTIVE_TAB.equals(target) ? "active tab" :
         OPTION_TEXT.equals(target) ? "option text" :
         INPUT_LABEL_TARGET.equals(target) ? "input label" :
         "title".equals(target) ? "title" : "whole assembly";
   }

   /** The calc table's source table columns, from the base worksheet; null when unknown. */
   private static ColumnSelection calcSourceColumns(Viewsheet viewsheet,
                                                    CalcTableVSAssembly calc)
   {
      SourceInfo source = calc.getSourceInfo();
      Worksheet worksheet = viewsheet.getBaseWorksheet();

      if(source == null || source.getSource() == null || worksheet == null) {
         return null;
      }

      return worksheet.getAssembly(source.getSource()) instanceof TableAssembly table ?
         table.getColumnSelection(true) : null;
   }

   /**
    * Computes the {@code TableDataPath[]} for a Crosstab/Table's data (body) region -- one
    * entry per distinct cell path the assembly's own live-rendered table actually reports,
    * mirroring what a human dragging over every data cell in the native Composer UI would send
    * (see {@code FormatPainterService}'s {@code paths != null} branch). Computed from the live
    * lens rather than the binding alone because a Crosstab's body paths encode structural
    * nesting (row/col dimension levels, subtotal/grand-total rows) that isn't derivable from the
    * binding without re-implementing {@link inetsoft.report.filter.CrossFilterDataDescriptor}'s
    * own path construction -- reusing {@link TableDataDescriptor#getCellDataPath} instead keeps
    * this correct by construction for both a Crosstab and a plain Table. Column/row HEADER
    * label cells (the header row/column text, distinct from the assembly's own title bar) are
    * excluded -- only the body region is "data".
    *
    * <p>When {@code field} is non-blank, the result is narrowed to just that one column's
    * paths. The caller's typed column name is resolved to a column INDEX first (scanning the
    * live lens's rendered header row, the same convention
    * {@code TableBindingService.setColumnWidths}'s {@code scanForColumnMatch} uses, refusing
    * loud on 0 or more than 1 match), and paths are then filtered by
    * {@link TableDataDescriptor#isColDataPath} against that resolved index -- never by
    * string-comparing the caller's typed value against {@code path.getPath()[0]} directly.
    * {@code isColDataPath} and the rendered-header scan key off two notions of "this column's
    * header" that are not guaranteed to agree (see {@code DefaultTableDataDescriptor.getHeader}'s
    * own comment) -- e.g. after a column renamed via {@code set_column_labels} or a script-set
    * header -- so resolving to an index once and filtering by that same index on both sides is
    * what keeps the two notions from ever needing to agree with each other.
    *
    * <p>On a Crosstab, {@code isColDataPath} is meaningless ({@code CrossFilterDataDescriptor}
    * always answers false) and one measure repeats across many rendered columns or rows, so
    * {@code field} instead names one aggregate: it is resolved to that aggregate's data header
    * ({@link #resolveCrosstabMeasureKey}) and only the {@code SUMMARY}/{@code GRAND_TOTAL}
    * paths ending in that header are kept -- the other measures' cells and the dimension
    * {@code GROUP_HEADER} cells are left alone.
    *
    * <p>When {@code cellPath} is also non-empty, the Crosstab's already measure-scoped result is
    * narrowed further to the one path whose own {@code getPath()} -- with the trailing measure
    * element stripped ({@link #dimensionTuple}) -- equals {@code cellPath} exactly: the row-
    * dimension members (bound order) followed by the column-dimension members (bound order),
    * deterministic per {@link inetsoft.report.filter.CrossFilterDataDescriptor#createList}, not
    * an accident of rendering. Refused outright for a plain Table (its body path never carries
    * row/dimension information to match a tuple against) and when {@code field} is blank (a bare
    * tuple is ambiguous across measures that would otherwise share it).
    *
    * @throws IllegalArgumentException if {@code name} does not resolve to a Crosstab or Table,
    *                                  if {@code field} matches zero or more than one rendered
    *                                  column (Table) or aggregate (Crosstab), if {@code cellPath}
    *                                  is non-empty against a plain Table or without {@code field},
    *                                  or if {@code cellPath} matches no currently rendered cell
    */
   private static TableDataPath[] computeDataRegionPaths(RuntimeViewsheet rvs, String name,
                                                          String field, List<String> cellPath)
      throws Exception
   {
      Viewsheet viewsheet = rvs.getViewsheet();
      VSAssembly assembly = viewsheet == null ? null : viewsheet.getAssembly(name);

      if(!(assembly instanceof CrosstabVSAssembly) && !(assembly instanceof TableVSAssembly)) {
         throw new IllegalArgumentException(
            "set_format: target 'data' only applies to a Crosstab or Table assembly; '" + name +
            "' is " + (assembly == null ? "not found" :
                       assembly.getClass().getSimpleName()) + "." + selectionTargetsHint(assembly));
      }

      boolean isCrosstab = assembly instanceof CrosstabVSAssembly;
      boolean hasCellPath = cellPath != null && !cellPath.isEmpty();

      if(hasCellPath && !isCrosstab) {
         throw new IllegalArgumentException(
            "set_format: 'cellPath' only applies to a Crosstab; '" + name + "' is a plain " +
            "Table, whose body TableDataPath is always just the one-element column header -- " +
            "a Table has no row/dimension-member information for 'cellPath' to match against. " +
            "Omit 'cellPath' and use 'field' alone to scope a Table's 'data' write to one " +
            "column.");
      }

      boolean hasField = field != null && !field.isBlank();

      if(hasCellPath && !hasField) {
         throw new IllegalArgumentException(
            "set_format: 'cellPath' on Crosstab '" + name + "' requires 'field' naming the one " +
            "measure it belongs to -- several measures can otherwise share the same row/column " +
            "tuple, differing only in the trailing measure name 'cellPath' leaves out.");
      }

      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty()) {
         return new TableDataPath[0];
      }

      VSTableLens lens = TableLensGuard.lensOrNull(box.get(), name, false);

      if(lens == null) {
         return new TableDataPath[0];
      }

      TableDataDescriptor desc = lens.getDescriptor();
      LinkedHashSet<TableDataPath> paths = new LinkedHashSet<>();
      Set<String> cellPathCandidates = hasCellPath ? new LinkedHashSet<>() : null;
      int colCount = lens.getColCount();

      // Bounded defensively against a pathological lens that never stops reporting more rows --
      // the distinct path SET is small regardless of row count (a body path encodes structural
      // nesting, not the cell's actual value), so this cap is never load-bearing for a real
      // Crosstab/Table.
      // A Crosstab's TableDataDescriptor (CrossFilterDataDescriptor) reuses GROUP_HEADER/
      // SUMMARY/GRAND_TOTAL for BOTH a header-band label cell (row/col dimension label, a
      // subtotal's label, the grand-total row/col's "Total" label) and a genuine body-band
      // value cell -- type alone can't tell them apart (bug 76981). Only cell POSITION,
      // relative to the crosstab's own header row/col band (getHeaderRowCount()/
      // getHeaderColCount() -- the same boundary VSTableLens itself already uses to decide
      // header-vs-body at render time), draws that line correctly. A plain Table's descriptor
      // (DefaultTableDataDescriptor) never emits those reused types -- only HEADER, DETAIL and
      // TRAILER -- so the original type-only check is kept for it unchanged.
      String measureKey = hasField && isCrosstab ?
         resolveCrosstabMeasureKey(lens, field, name, assembly.getFormatInfo()) : null;
      Integer resolvedCol = hasField && !isCrosstab ? resolveColumnIndex(lens, field, name) : null;

      for(int row = 0; row < MAX_DATA_REGION_ROWS && lens.moreRows(row); row++) {
         for(int col = 0; col < colCount; col++) {
            TableDataPath path = desc.getCellDataPath(row, col);

            if(path == null || (resolvedCol != null && !desc.isColDataPath(resolvedCol, path))) {
               continue;
            }

            boolean isBody = isCrosstab ? isBodyCell(lens, row, col) :
               path.getType() != TableDataPath.HEADER;

            // Field-scoped on a Crosstab: within the body band, keep only this measure's value
            // cells (normal summary and sub/grand totals) -- see resolveCrosstabMeasureKey.
            if(isBody && (measureKey == null || isMeasureBodyType(path.getType()) &&
               measureKey.equals(lastPathElement(path))))
            {
               if(!hasCellPath) {
                  paths.add(path);
                  continue;
               }

               // Further scoped to one cell: match the row+column dimension-member tuple with
               // the trailing measure element stripped (field, above, already picked the
               // measure) -- see this method's own javadoc and CrossFilterDataDescriptor.
               List<String> tuple = dimensionTuple(path);
               cellPathCandidates.add(tuple.toString());

               if(tuple.equals(cellPath)) {
                  paths.add(path);
               }
            }
         }
      }

      if(hasCellPath && paths.isEmpty()) {
         throw new IllegalArgumentException(
            "set_format: no '" + field + "' cell on Crosstab '" + name + "' has the row/column " +
            "tuple " + cellPath + ". " + (cellPathCandidates.isEmpty() ?
            "No '" + field + "' cells are currently rendered." :
            "Available tuples for '" + field + "': " +
            String.join(", ", cellPathCandidates) + "."));
      }

      return paths.toArray(new TableDataPath[0]);
   }

   /**
    * A Crosstab body path's row+column dimension-member tuple -- {@code path.getPath()} with the
    * trailing measure element ({@link #lastPathElement}) stripped, the same tuple {@code
    * cellPath} is matched against. Empty (not null) for a true grand-total cell with no bound
    * dimension on either side.
    */
   private static List<String> dimensionTuple(TableDataPath path) {
      String[] parts = path.getPath();
      return parts == null || parts.length == 0 ?
         List.of() : Arrays.asList(parts).subList(0, parts.length - 1);
   }

   /**
    * Attempts to resolve {@code cellPath} as real dimension-MEMBER values -- its documented,
    * intended use -- against the Crosstab's actually-rendered data, and, if a body cell genuinely
    * has that member combination, formats just that one cell through a synthesized per-cell
    * {@link Highlight} condition instead of {@link #computeDataRegionPaths}'s shared per-band
    * {@code TableDataPath} write (bug 80443: every body {@code TableDataPath} is built from
    * static header names and shared by every cell at the same row/col nesting, so a direct write
    * there can only ever address a whole band, never one cell). A {@link HighlightGroup}'s
    * condition, by contrast, is evaluated per rendered row/col against the real
    * {@link CrossFilter} data ({@link CrosstabConditionGroup}) -- the same mechanism a human's
    * native-UI highlight rule already uses to single out one cell sharing a {@code TableDataPath}
    * with five siblings.
    *
    * <p>Returns {@code false} -- no side effect at all -- when this isn't a Crosstab, {@code field}
    * is missing, or no rendered body cell actually has the requested member tuple, leaving the
    * caller to fall back to {@link #computeDataRegionPaths}'s own existing validation and refusal
    * (including the one genuine singleton match it already handles correctly: the grand-total
    * corner's structural, never-shared {@code TableDataPath}).
    */
   private static boolean tryApplyCellPathHighlight(RuntimeViewsheet rvs, String name, String field,
                                                     List<String> cellPath,
                                                     VSObjectFormatInfoModel format, boolean reset)
      throws Exception
   {
      Viewsheet viewsheet = rvs.getViewsheet();
      VSAssembly assembly = viewsheet == null ? null : viewsheet.getAssembly(name);

      if(!(assembly instanceof CrosstabVSAssembly) || field == null || field.isBlank()) {
         return false;
      }

      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty()) {
         return false;
      }

      VSTableLens lens = TableLensGuard.lensOrNull(box.get(), name, false);

      if(lens == null) {
         return false;
      }

      CrossFilter crossFilter = Util.getCrossFilter(lens);

      if(crossFilter == null) {
         return false;
      }

      TableDataDescriptor desc = lens.getDescriptor();
      String measureKey = resolveCrosstabMeasureKey(lens, field, name, assembly.getFormatInfo());
      int colCount = lens.getColCount();

      for(int row = 0; row < MAX_DATA_REGION_ROWS && lens.moreRows(row); row++) {
         for(int col = 0; col < colCount; col++) {
            TableDataPath path = desc.getCellDataPath(row, col);

            if(path == null || !isBodyCell(lens, row, col) || !isMeasureBodyType(path.getType()) ||
               !measureKey.equals(lastPathElement(path)))
            {
               continue;
            }

            List<String> dims = dimensionTuple(path);

            if(dims.size() != cellPath.size()) {
               continue;
            }

            // The real per-cell lookup -- the same one CrosstabConditionGroup.evaluate() uses --
            // keyed by the crosstab's own header names (dims, e.g. "REGION"/"YR"), not by
            // dimensionTuple's header-name-as-placeholder trick computeDataRegionPaths relies on.
            Map<Object, Object> memberValues = crossFilter.getKeyValuePairs(row, col, new HashMap<>());
            boolean matches = true;

            for(int i = 0; i < dims.size(); i++) {
               Object actual = memberValues.get(dims.get(i));

               if(!Tool.equals(cellPath.get(i), actual == null ? null : actual.toString())) {
                  matches = false;
                  break;
               }
            }

            if(matches) {
               applyCellPathHighlight((CrosstabVSAssembly) assembly, path, dims, cellPath, lens,
                                      row, col, format, reset);
               return true;
            }
         }
      }

      return false;
   }

   /**
    * Writes (or, on reset, removes) one {@code cellPath}'s synthesized {@link Highlight}: an AND
    * of per-dimension equality conditions (field = the Crosstab's own header name, e.g.
    * {@code "REGION"}; value = the matching {@code cellPath} member, e.g. {@code "West"}),
    * evaluated by {@code CrosstabConditionGroup} against the real rendered (row, col) data.
    * Additive: merges into whatever {@link HighlightGroup} already exists at this band's path
    * (keyed by a name derived from {@code cellPath}, so a repeat call with the same {@code
    * cellPath} updates its own entry instead of accumulating a duplicate), never replacing any
    * other highlight already on this table.
    */
   private static void applyCellPathHighlight(CrosstabVSAssembly assembly, TableDataPath bandPath,
                                               List<String> dimensionNames, List<String> cellPath,
                                               VSTableLens lens, int row, int col,
                                               VSObjectFormatInfoModel format, boolean reset)
   {
      TableDataVSAssemblyInfo info = (TableDataVSAssemblyInfo) assembly.getInfo();
      TableHighlightAttr attr = info.getHighlightAttr();
      String highlightName = cellPathHighlightName(cellPath);

      if(reset) {
         HighlightGroup existing = attr == null ? null : attr.getHighlight(bandPath);

         if(existing != null) {
            existing.removeHighlight(highlightName);
            attr.setHighlight(bandPath, existing);
         }

         return;
      }

      if(attr == null) {
         attr = new TableHighlightAttr();
         info.setHighlightAttr(attr);
      }

      HighlightGroup group = attr.getHighlight(bandPath);

      if(group == null) {
         group = new HighlightGroup();
      }

      ConditionList conditions = new ConditionList();
      Field[] available = TableHighlightAttr.getAvailableFields(lens, row, col);

      for(int i = 0; i < dimensionNames.size(); i++) {
         if(i > 0) {
            conditions.append(new JunctionOperator(JunctionOperator.AND, 0));
         }

         String dataType = XSchema.STRING;

         for(Field f : available) {
            if(f != null && dimensionNames.get(i).equals(f.getName())) {
               dataType = f.getDataType();
               break;
            }
         }

         Condition condition = new Condition();
         condition.setType(dataType);
         condition.setOperation(XCondition.EQUAL_TO);
         condition.addValue(cellPath.get(i));
         conditions.append(
            new ConditionItem(new AttributeRef(null, dimensionNames.get(i)), condition, 0));
      }

      Highlight highlight = new TextHighlight();
      highlight.setName(highlightName);
      highlight.setConditionGroup(conditions);
      applyHighlightFormat(highlight, format);

      group.addHighlight(highlightName, highlight);
      attr.setHighlight(bandPath, group);
   }

   /**
    * Deterministic per-{@code cellPath} name so a repeat {@code set_format} call on the same
    * {@code cellPath} updates its own {@link HighlightGroup} entry ({@code addHighlight} keys by
    * name) instead of accumulating a duplicate rule every time.
    */
   private static String cellPathHighlightName(List<String> cellPath) {
      return "wiz-cellPath:" + String.join("\u0000", cellPath);
   }

   /**
    * Minimal {@code VSObjectFormatInfoModel -> Highlight} style mapping: a {@link Highlight}
    * carries only foreground/background/font (see that interface), not the full CSS-aware
    * {@code VSCompositeFormat} set_format's other targets write through {@code
    * FormatPainterService.changeFormat} -- sufficient for what a cell highlight can actually
    * display.
    */
   private static void applyHighlightFormat(Highlight highlight, VSObjectFormatInfoModel format) {
      if(format == null) {
         return;
      }

      if(format.getColor() != null) {
         highlight.setForeground(Tool.getColorFromHexString(format.getColor()));
      }

      if(format.getBackgroundColor() != null) {
         highlight.setBackground(Tool.getColorFromHexString(format.getBackgroundColor()));
      }

      if(format.getFont() != null) {
         highlight.setFont(format.getFont().toFont());
      }
   }

   /**
    * Computes the {@code TableDataPath[]} for a Crosstab/Table's HEADER region -- the row/
    * column dimension label cells (and, on a Crosstab, the aggregate/measure header and any
    * subtotal-header cells) -- as opposed to {@link #computeDataRegionPaths}'s body region.
    * Mirrors that method's own live-lens walk, just inverting the type filter: collects every
    * path whose type is {@link TableDataPath#HEADER}, {@link TableDataPath#GROUP_HEADER}, or
    * {@link TableDataPath#SUMMARY_HEADER} instead of excluding {@code HEADER}. Bug 76917: the
    * render engine ({@code VSFormatTableLens}) and the shared format-write engine
    * ({@code FormatPainterService}) already support a header-cell-scoped format override that
    * beats an active table style (the same mechanism the native Composer UI's own per-cell
    * Format action uses) -- this method is what finally gives {@code target: "header"} a path
    * to hand it.
    *
    * <p>A {@code TableDataPath.HEADER}-typed path is also how
    * {@link inetsoft.report.filter.CrossFilterDataDescriptor} marks a Crosstab's synthetic
    * blank/invalid corner cells (see its own {@code getCellDataPath}) -- those get swept into
    * this result too under a plain type match. That's harmless (the cells are blank, so
    * formatting them has no visible rendering effect) and deliberately not filtered out
    * separately, since doing so would need distinguishing them from a genuine header cell by
    * more than type alone.
    *
    * <p>Same {@code field} scoping as {@link #computeDataRegionPaths}: a plain Table column by
    * resolved index; on a Crosstab, one aggregate -- keeping only the {@code HEADER}-typed
    * measure-header paths ending in that aggregate's data header. Scoping a Crosstab's
    * dimension header by name is not supported; {@code field} there always names an aggregate.
    *
    * @throws IllegalArgumentException if {@code name} does not resolve to a Crosstab or Table,
    *                                  or if {@code field} matches zero or more than one rendered
    *                                  column (Table) or aggregate (Crosstab)
    */
   private static TableDataPath[] computeHeaderRegionPaths(RuntimeViewsheet rvs, String name,
                                                            String field)
      throws Exception
   {
      return computeHeaderRegionPaths(rvs, name, field, false);
   }

   /**
    * @param bandOnly target {@code headerRow}: on a Crosstab keep only the header band -- every
    *                 cell in the rows above the data ({@code row < getHeaderRowCount()}), in
    *                 every column -- so the row-dimension labels (and, in a stacked-measure
    *                 layout, the measure-name labels under them) keep their own format. It is a
    *                 positional cut of the same header region, so it is a subset of it and
    *                 disjoint from the row-label and body cells. A plain Table has a single
    *                 header row, so there it equals the whole header region.
    */
   private static TableDataPath[] computeHeaderRegionPaths(RuntimeViewsheet rvs, String name,
                                                            String field, boolean bandOnly)
      throws Exception
   {
      Viewsheet viewsheet = rvs.getViewsheet();
      VSAssembly assembly = viewsheet == null ? null : viewsheet.getAssembly(name);

      if(!(assembly instanceof CrosstabVSAssembly) && !(assembly instanceof TableVSAssembly)) {
         throw new IllegalArgumentException(
            "set_format: target '" + (bandOnly ? "headerRow" : "header") +
            "' only applies to a Crosstab or Table assembly; '" +
            name + "' is " + (assembly == null ? "not found" :
                       assembly.getClass().getSimpleName()) + "." +
            selectionTargetsHint(assembly));
      }

      boolean hasField = field != null && !field.isBlank();
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty()) {
         return new TableDataPath[0];
      }

      VSTableLens lens = TableLensGuard.lensOrNull(box.get(), name, false);

      if(lens == null) {
         return new TableDataPath[0];
      }

      TableDataDescriptor desc = lens.getDescriptor();
      LinkedHashSet<TableDataPath> paths = new LinkedHashSet<>();
      int colCount = lens.getColCount();

      // Mirror image of computeDataRegionPaths's own isCrosstab split -- see its comment. Kept
      // as the exact logical negation (isBodyCell for a Crosstab, isHeaderFamilyType for a
      // plain Table) so the two methods still exactly partition every rendered cell: body XOR
      // header, never both, never neither.
      boolean isCrosstab = assembly instanceof CrosstabVSAssembly;
      String measureKey = hasField && isCrosstab ?
         resolveCrosstabMeasureKey(lens, field, name, assembly.getFormatInfo()) : null;
      Integer resolvedCol = hasField && !isCrosstab ? resolveColumnIndex(lens, field, name) : null;

      // Same defensive row cap as computeDataRegionPaths -- see its own comment.
      for(int row = 0; row < MAX_DATA_REGION_ROWS && lens.moreRows(row); row++) {
         for(int col = 0; col < colCount; col++) {
            TableDataPath path = desc.getCellDataPath(row, col);

            if(path == null || (resolvedCol != null && !desc.isColDataPath(resolvedCol, path))) {
               continue;
            }

            boolean isHeader = isCrosstab ?
               bandOnly ? row < lens.getHeaderRowCount() : !isBodyCell(lens, row, col) :
               isHeaderFamilyType(path.getType());

            // Field-scoped on a Crosstab: within the header band, keep only this measure's own
            // measure-header cells. Side-by-side measures with no column dimension render them
            // as GROUP_HEADER (see CrossFilterDataDescriptor.fixSummaryHeaderPath), so that type
            // is accepted too, but only in the header rows: a row-dimension value that happens
            // to equal a measure name sits in the header columns and must not match.
            if(isHeader && (measureKey == null || isMeasureHeaderCell(lens, row, path, measureKey)))
            {
               paths.add(path);
            }
         }
      }

      return paths.toArray(new TableDataPath[0]);
   }

   private static boolean isMeasureHeaderCell(VSTableLens lens, int row, TableDataPath path,
                                              String measureKey)
   {
      boolean type = path.getType() == TableDataPath.HEADER ||
         path.getType() == TableDataPath.GROUP_HEADER && row < lens.getHeaderRowCount();
      return type && measureKey.equals(lastPathElement(path));
   }

   private static boolean isHeaderFamilyType(int type) {
      return type == TableDataPath.HEADER || type == TableDataPath.GROUP_HEADER ||
         type == TableDataPath.SUMMARY_HEADER;
   }

   /** A Crosstab measure's value cells -- a normal summary cell or a (sub/grand) total cell. */
   private static boolean isMeasureBodyType(int type) {
      return type == TableDataPath.SUMMARY || type == TableDataPath.GRAND_TOTAL;
   }

   private static String lastPathElement(TableDataPath path) {
      String[] parts = path.getPath();
      return parts == null || parts.length == 0 ? null : parts[parts.length - 1];
   }

   /**
    * Resolves a caller-typed aggregate name on a Crosstab to that aggregate's data header -- the
    * last path element {@code CrossFilterDataDescriptor.getCellDataPath} appends to every one of
    * that measure's {@code SUMMARY}/{@code GRAND_TOTAL} body paths and its {@code HEADER}-typed
    * measure-header paths (the same convention {@code WizVsService.findHighlightCell} relies on).
    *
    * <p>The measure set is read from the live lens's body-band paths only ({@link #isBodyCell}):
    * a header-band subtotal/grand-total label cell shares the {@code SUMMARY}/{@code GRAND_TOTAL}
    * type but ends in a dimension value, not a data header (bug 76981), so it must never be
    * offered or matched as a measure. Each measure-header cell's
    * rendered text is also recorded as a label for its key, since a calc header, duplicate-suffix
    * or relabel can make the rendered text differ from the path header (the same
    * rendered-vs-path divergence {@link #resolveColumnIndex} guards against for a plain Table).
    * {@code field} is matched exactly against either first; only when nothing matches exactly is
    * the base-column form tried ({@code "Total"} for {@code "Sum(Total)"}).
    *
    * @throws IllegalArgumentException if {@code field} matches no aggregate, or more than one
    */
   private static String resolveCrosstabMeasureKey(VSTableLens lens, String field,
                                                   String assemblyName, FormatInfo formatInfo)
   {
      TableDataDescriptor desc = lens.getDescriptor();
      int colCount = lens.getColCount();
      Map<String, Set<String>> labels = new LinkedHashMap<>();
      List<int[]> headerCells = new ArrayList<>();

      for(int row = 0; row < MAX_DATA_REGION_ROWS && lens.moreRows(row); row++) {
         for(int col = 0; col < colCount; col++) {
            TableDataPath path = desc.getCellDataPath(row, col);
            String key = path == null ? null : lastPathElement(path);

            if(key == null) {
               continue;
            }

            if(isMeasureBodyType(path.getType()) && isBodyCell(lens, row, col)) {
               labels.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(key);
            }
            else if(path.getType() == TableDataPath.HEADER ||
               path.getType() == TableDataPath.GROUP_HEADER)
            {
               headerCells.add(new int[]{ row, col });
            }
         }
      }

      for(int[] cell : headerCells) {
         TableDataPath path = desc.getCellDataPath(cell[0], cell[1]);
         Set<String> keyLabels = labels.get(lastPathElement(path));

         if(keyLabels == null) {
            continue;
         }

         // Bug #81582: a header rename (set_column_labels / the Composer's own rename) is a
         // MESSAGE_FORMAT override applied only when the cell is formatted for display;
         // lens.getObject still returns the raw header, so the label shown on screen has to be
         // read from the assembly's FormatInfo.
         String alias = readHeaderAlias(formatInfo, path);

         if(alias != null && !alias.isEmpty()) {
            keyLabels.add(alias);
         }

         Object val = path.getType() == TableDataPath.HEADER ?
            lens.getObject(cell[0], cell[1]) : null;

         if(val != null) {
            keyLabels.add(val.toString());
         }
      }

      // A measure key named exactly wins: the second copy of a duplicated measure renders the
      // first copy's text in its header cell, so matching on labels alone calls both of them
      // "Sum(X)" and refuses the exact name as ambiguous.
      if(labels.containsKey(field)) {
         return field;
      }

      List<String> matches = new ArrayList<>();

      for(Map.Entry<String, Set<String>> entry : labels.entrySet()) {
         if(entry.getValue().contains(field)) {
            matches.add(entry.getKey());
         }
      }

      if(matches.isEmpty()) {
         for(Map.Entry<String, Set<String>> entry : labels.entrySet()) {
            for(String label : entry.getValue()) {
               int open = label.indexOf('(');
               int close = label.lastIndexOf(')');

               if(open > 0 && close > open && label.substring(open + 1, close).equals(field)) {
                  matches.add(entry.getKey());
                  break;
               }
            }
         }
      }

      if(matches.isEmpty()) {
         throw new IllegalArgumentException(
            "'" + field + "' is not an aggregate on Crosstab '" + assemblyName + "' right now; " +
            "on a Crosstab 'field' names one measure. " + (labels.isEmpty() ?
            "No aggregates are currently rendered." :
            "Available: " + availableMeasures(labels) + "."));
      }

      if(matches.size() > 1) {
         throw new IllegalArgumentException(
            "'" + field + "' matches " + matches.size() + " aggregates on Crosstab '" +
            assemblyName + "' (" + String.join(", ", matches) + ") -- pass the full measure " +
            "name to pick one.");
      }

      return matches.get(0);
   }

   /** The measure keys, each followed by its renamed labels, e.g. {@code Revenue (Sum(Amt))}. */
   private static String availableMeasures(Map<String, Set<String>> labels) {
      List<String> out = new ArrayList<>();

      for(Map.Entry<String, Set<String>> entry : labels.entrySet()) {
         List<String> renamed = new ArrayList<>(entry.getValue());
         renamed.remove(entry.getKey());
         out.add(renamed.isEmpty() ? entry.getKey() :
                 String.join(" / ", renamed) + " (" + entry.getKey() + ")");
      }

      return String.join(", ", out);
   }

   private static String readHeaderAlias(FormatInfo formatInfo, TableDataPath path) {
      VSCompositeFormat format = formatInfo == null ? null : formatInfo.getFormat(path);
      VSFormat ufmt = format == null ? null : format.getUserDefinedFormat();

      if(ufmt == null || !VSFormat.MESSAGE_FORMAT.equals(ufmt.getFormatValue())) {
         return null;
      }

      return ufmt.getFormatExtentValue();
   }

   /**
    * Whether {@code (row, col)} sits in a Crosstab's body (data) region rather than its header
    * row/col band, per the crosstab lens's own authoritative boundary -- the identical
    * {@code getHeaderRowCount()}/{@code getHeaderColCount()} split {@link VSTableLens} already
    * uses to decide header-vs-body at render time ({@code VSTableLens.getObject}), and the
    * identical idiom {@link inetsoft.report.filter.CrossCalcFilter} uses for the same purpose
    * on its own crosstab-flavored lens. See bug 76981: a Crosstab's {@code TableDataPath} type
    * alone (e.g. {@code GROUP_HEADER}, or a header-band {@code SUMMARY}/{@code GRAND_TOTAL}
    * label cell that shares its type with a genuine body-band value cell) can't reliably
    * distinguish header-band from body-band cells; position can.
    */
   private static boolean isBodyCell(VSTableLens lens, int row, int col) {
      return row >= lens.getHeaderRowCount() && col >= lens.getHeaderColCount();
   }

   /**
    * Resolves a caller-typed column name to its rendered column index, scanning
    * {@code lens}'s header row for a matching rendered cell value -- the same convention
    * {@code TableBindingService.setColumnWidths}'s {@code scanForColumnMatch} uses against the
    * live {@code VSTableLens}. Kept local to this class rather than shared, since the two
    * call sites resolve against different row ranges ({@code setColumnWidths} also scans
    * frozen header columns, which a plain Table's data-region format has no equivalent of).
    *
    * @throws IllegalArgumentException if {@code field} matches zero or more than one column
    */
   private static int resolveColumnIndex(VSTableLens lens, String field, String assemblyName) {
      int headerRows = lens.getHeaderRowCount();
      int colCount = lens.getColCount();
      List<Integer> matches = new ArrayList<>();

      for(int row = 0; row < headerRows; row++) {
         for(int col = 0; col < colCount; col++) {
            Object val = lens.getObject(row, col);

            if(Objects.equals(field, val == null ? null : val.toString()) &&
               !matches.contains(col))
            {
               matches.add(col);
            }
         }
      }

      if(matches.isEmpty()) {
         throw new IllegalArgumentException(
            "'" + field + "' is not a visible column on '" + assemblyName + "' right now.");
      }

      if(matches.size() > 1) {
         throw new IllegalArgumentException(
            "'" + field + "' matches " + matches.size() + " rendered columns on '" +
            assemblyName + "' -- format cannot be scoped by name when it's ambiguous.");
      }

      return matches.get(0);
   }

   private static final int MAX_DATA_REGION_ROWS = 100_000;

   /**
    * Refuses a date/time format on a calc-table cell whose output is known to be numeric. A date
    * format reads a number as epoch milliseconds, so a Sum or Count cell would render as
    * 1970-01-01 and nothing downstream would reveal it. Runs before the write (read-only
    * resolve) so a refused request leaves no undo step, no write-revision bump and no refresh
    * behind. Only a KNOWN numeric type is refused ({@link CalcTableService#cellOutputType}).
    *
    * <p>Unlike {@code set_format}'s field-scoped data write, a cell format has no exemption for
    * a numeric column that really holds epoch milliseconds: such a cell is refused too, and a
    * caller who wants a date there should bind the cell to a date field.
    */
   private String refuseDateFormatOnNumericCell(String sessionToken, Principal user,
                                                CellFormatRequest request)
      throws Exception
   {
      if(request.reset()) {
         return refuseResetUnderObjectDateFormat(sessionToken, user, request);
      }

      if(request.format() == null || request.format().getFormat() == null ||
         !CalcTableService.isDateLikeFormat(request.format().getFormat()))
      {
         return null;
      }

      RuntimeViewsheet rvs = sessions.resolve(sessionToken, user);

      if(rvs == null) {
         return null;
      }

      calcService.cellFormatPath(rvs, request.assembly(), request.row(), request.col());
      calcService.requireNotMerged(rvs, request.assembly(), request.row(), request.col());
      String type = calcService.cellOutputType(rvs, request.assembly(), request.row(),
                                               request.col());

      if(!CalcTableService.isDateFormatOnNumericOutput(request.format().getFormat(), type)) {
         return null;
      }

      String bound = calcService.describeCellBinding(rvs, request.assembly(), request.row(),
                                                     request.col());

      throw new IllegalArgumentException(
         "set_calc_cell_format: a " + request.format().getFormat() + " on cell [" +
         request.row() + "," + request.col() + "] of '" + request.assembly() + "'" +
         (bound == null ? "" : " (" + bound + ")") +
         " would render its numeric value as a 1970-01-01 date (numbers are read as epoch " +
         "milliseconds). The request was not applied. Use a numeric format such as " +
         "DecimalFormat or CurrencyFormat for numbers, or bind the cell to a date field " +
         "(for example Max or Min of a date column) to format it as a date.");
   }

   /**
    * Bug #80501: a reset clears the cell's own format, so under a whole-table date format a
    * numeric cell would then inherit it and render as 1970-01-01. Refuses a cell known to be
    * numeric and returns a disclosure for a formula cell, whose type is unknown
    * ({@link CalcTableService#checkResetUnderObjectDateFormat}). Read-only, before the write.
    */
   private String refuseResetUnderObjectDateFormat(String sessionToken, Principal user,
                                                   CellFormatRequest request)
      throws Exception
   {
      RuntimeViewsheet rvs = sessions.resolve(sessionToken, user);

      if(rvs == null) {
         return null;
      }

      calcService.cellFormatPath(rvs, request.assembly(), request.row(), request.col());
      calcService.requireNotMerged(rvs, request.assembly(), request.row(), request.col());
      return calcService.checkResetUnderObjectDateFormat(rvs, request.assembly(), request.row(),
                                                         request.col());
   }

   /**
    * {@code set_calc_cell_format}. Applies a format at one {@code CalcTable} cell's own
    * {@code TableDataPath} ({@link CalcTableService#cellFormatPath}) rather than the whole
    * object -- the same {@code event.getData()} per-path mechanism {@link #setFormat}'s
    * {@code target: "title"} already uses, just with a computed cell path instead of
    * {@link VSAssemblyInfo#TITLEPATH}. One call, one cell -- a caller wanting several cells
    * formatted makes several calls, matching {@code set_calc_cell_script}'s own granularity.
    */
   public List<String> setCellFormat(String sessionToken, Principal user, CellFormatRequest request,
                             String linkUri) throws Exception
   {
      if(request.assembly() == null || request.assembly().isBlank()) {
         throw new IllegalArgumentException("set_calc_cell_format requires 'assembly'.");
      }

      if(request.row() == null || request.col() == null) {
         throw new IllegalArgumentException(
            "set_calc_cell_format requires 'row' and 'col' -- calc-table cells are " +
            "addressed by coordinate.");
      }

      if(request.format() == null && !request.reset()) {
         throw new IllegalArgumentException(
            "set_calc_cell_format requires 'format' unless 'reset' is true.");
      }

      requireKnownAssemblies(sessionToken, user, List.of(request.assembly()));

      String resetNote = refuseDateFormatOnNumericCell(sessionToken, user, request);

      List<String> borderWarnings = new ArrayList<>();

      List<String> sessionWarnings = sessions.mutate(sessionToken, user, (rvs, runtimeId,
                                                                          dispatcher) -> {
         TableDataPath cellPath =
            calcService.cellFormatPath(rvs, request.assembly(), request.row(), request.col());
         calcService.requireNotMerged(rvs, request.assembly(), request.row(), request.col());

         FormatVSObjectEvent event = new FormatVSObjectEvent();
         event.setFormat(request.format());
         event.setReset(request.reset());
         event.setObjects(new String[]{ request.assembly() });
         event.setCharts(new String[0]);

         ArrayList<TableDataPath[]> data = new ArrayList<>();
         data.add(new TableDataPath[]{ cellPath });
         event.setData(data);

         warnSharedEdgeBorderColor(rvs, request.reset(), request.format(), request.formatKeys(),
                                   List.of(request.assembly()), data, borderWarnings);

         for(FormatVSObjectEvent part :
            seededEvents(rvs, request.format(), request.reset(), request.formatKeys(),
                         List.of(request.assembly()), data, event))
         {
            painter.setFormat(runtimeId, part, user, dispatcher, linkUri);
         }
      });

      if(sessionWarnings != null) {
         borderWarnings.addAll(sessionWarnings);
      }

      if(resetNote != null) {
         borderWarnings.add(resetNote);
      }

      return borderWarnings;
   }

   /**
    * {@code get_calc_cell_format}. The read side of {@link #setCellFormat}'s own
    * {@code TableDataPath} -- resolves the identical cell path and reads it back through
    * {@link FormatPainterService#getFormat}, the same mechanism the Composer's own format pane
    * uses to show a selection's current format. {@code null} means the cell has no user-defined
    * format of its own -- never formatted, or cleared by {@code reset} -- so it inherits from the
    * table's whole-object format and table style, the same "no override" convention
    * {@code get_calc_cell_script} uses for a cell with no script. The decision is made from the
    * cell's own stored format entry (its user-defined flags, or a CSS class/id), not from the
    * painter's pane model, which always carries defaults. A reset leaves the entry in place with
    * every flag cleared, so entry presence alone is not "has a format". A non-null result is that
    * pane model for the cell, not the rendered style. Setting a value equal to the pane default
    * leaves its flag unset, so a cell whose only set values were default-equal also reads null.
    */
   public Map<String, Object> getCellFormat(String sessionToken, Principal user, String assembly,
                                            int row, int col) throws Exception
   {
      if(assembly == null || assembly.isBlank()) {
         throw new IllegalArgumentException("get_calc_cell_format requires 'assembly'.");
      }

      return sessions.read(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         TableDataPath cellPath = calcService.cellFormatPath(rvs, assembly, row, col);

         Map<String, Object> out = new LinkedHashMap<>();
         out.put("assembly", assembly);
         out.put("row", row);
         out.put("col", col);

         if(!hasOwnCellFormat(rvs, assembly, cellPath)) {
            out.put("format", null);
            return out;
         }

         GetVSObjectFormatEvent event = new GetVSObjectFormatEvent();
         event.setName(assembly);
         event.setDataPath(cellPath);
         painter.getFormat(runtimeId, event, user, dispatcher);

         VSObjectFormatInfoModel model = null;

         for(CapturingCommandDispatcher.Command command : dispatcher.getCapturedCommands()) {
            if(command.getCommand() instanceof SetCurrentFormatCommand current) {
               model = current.getModel();
               break;
            }
         }

         out.put("format", model == null ? null : toWireFormat(model));
         return out;
      });
   }

   /**
    * Whether the cell has a user-defined format of its own. The plain (non-mutating) lookup is
    * used on purpose: unlike the painter's, it does not touch the stored entry. VSCSSFormat's
    * defined flags are only ever set when parsing XML, so a runtime cssClass/cssID is checked
    * directly.
    */
   private static boolean hasOwnCellFormat(RuntimeViewsheet rvs, String assembly,
                                           TableDataPath cellPath)
   {
      VSAssembly vsAssembly = rvs == null || rvs.getViewsheet() == null ? null :
         rvs.getViewsheet().getAssembly(assembly);
      VSAssemblyInfo info = vsAssembly == null ? null : vsAssembly.getVSAssemblyInfo();
      FormatInfo formatInfo = info == null ? null : info.getFormatInfo();
      VSCompositeFormat own = formatInfo == null ? null : formatInfo.getFormat(cellPath);

      if(own == null) {
         return false;
      }

      return own.isDefined() || own.getCSSFormat().getCSSClass() != null ||
         own.getCSSFormat().getCSSID() != null;
   }

   /**
    * The inverse of {@link #parseFormat}: a plain, JSON-safe map of the same CSS-shaped fields
    * {@code set_format}/{@code set_calc_cell_format} accept, so a caller can feed a read-back
    * value straight into another format call. Returning {@code model} itself would leak its
    * {@code @JsonTypeInfo} Java class name into the response -- precisely the leak
    * {@link #parseFormat} exists to avoid on the way in.
    */
   private static Map<String, Object> toWireFormat(VSObjectFormatInfoModel model) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("color", model.getColor());
      out.put("backgroundColor", model.getBackgroundColor());
      out.put("font", model.getFont());
      out.put("align", model.getAlign());
      out.put("format", model.getFormat());
      out.put("formatSpec", model.getFormatSpec());
      out.put("borderTopStyle", model.getBorderTopStyle());
      out.put("borderTopColor", model.getBorderTopColor());
      out.put("borderLeftStyle", model.getBorderLeftStyle());
      out.put("borderLeftColor", model.getBorderLeftColor());
      out.put("borderBottomStyle", model.getBorderBottomStyle());
      out.put("borderBottomColor", model.getBorderBottomColor());
      out.put("borderRightStyle", model.getBorderRightStyle());
      out.put("borderRightColor", model.getBorderRightColor());
      out.put("roundCorner", model.getRoundCorner());
      out.put("wrapText", model.isWrapText());
      out.put("presenter", model.getPresenter());
      out.put("cssClass", model.getCssClass());
      out.put("cssID", model.getCssID());
      return out;
   }

   /**
    * What {@code get_format} reads: the format stored for one target, addressed the way
    * {@code set_format} writes it.
    *
    * @param assembly the assembly's name; omitted for target {@code viewsheet}
    * @param target   {@code object} (default), {@code title}, {@code viewsheet},
    *                 {@code activeTab}, {@code calendarHeader}, {@code calendarGrid},
    *                 {@code optionText}, {@code inputLabel}, {@code plotLabel} or {@code text}
    * @param field    the chart column for {@code plotLabel} (a bound measure; optional when the
    *                 chart has exactly one) and {@code text} (required); for a Table/Crosstab's
    *                 {@code data}/{@code header} the optional column or aggregate to scope to
    * @param level    the 0-based Selection Tree level for {@code cell}/{@code measureText}/
    *                 {@code measureBar}/{@code measureBarNegative}; null for every level
    */
   public record FormatReadRequest(String assembly, String target, String field, Integer level) {
      public FormatReadRequest(String assembly, String target, String field) {
         this(assembly, target, field, null);
      }
   }

   /**
    * The read counterpart of {@link #setFormat} for the targets whose format lives at one
    * addressable place -- the assembly's own, its title bar, its calendar/tab/option/input-label
    * regions, the dashboard's own, and a chart's data-label / text-field format.
    *
    * <p>The result is the format <em>stored</em> for that target, not the rendered style: a value
    * never set is absent from the map (an untouched title has no font), and a target with no
    * user-defined format of its own reads {@code format: null}, the same convention
    * {@link #getCellFormat} uses. Every key present is one the stored entry itself defines, so
    * the map can be fed to {@code set_format} unchanged.
    *
    * <p>A chart's {@code plotLabel}/{@code text} go through the painter's region reader, which
    * carries font, colour, background colour and alpha and alignment only (no borders or round
    * corner -- a text region has none); {@code plotLabel} reads the measure's show-value format
    * and {@code text} the text-aesthetic field's.
    *
    * <p>Targets with no single place to read are refused by name, never answered with a default:
    * {@code field} (writes several places), {@code data}/{@code header}/{@code cell}/
    * {@code measureText}/{@code measureBar}/{@code measureBarNegative} (per-cell or per-region
    * paths) and the chart axis/legend targets, which {@code get_chart_region_format} reads.
    */
   public Map<String, Object> getFormat(String sessionToken, Principal user,
                                        FormatReadRequest request)
      throws Exception
   {
      String target = requireReadTarget(request.target());
      boolean sheet = VIEWSHEET.equals(target);
      boolean chartLabel = PLOT_LABEL.equals(target) || "text".equals(target);
      String assembly = request.assembly() == null || request.assembly().isBlank() ? null :
         request.assembly();
      String field = request.field() == null || request.field().isBlank() ? null :
         request.field();

      if(sheet && assembly != null) {
         throw new IllegalArgumentException(
            "get_format: target 'viewsheet' reads the dashboard itself, so 'assembly' must be " +
            "omitted; got '" + assembly + "'. To read an assembly use target 'object'.");
      }

      if(!sheet && assembly == null) {
         throw new IllegalArgumentException(
            "get_format requires 'assembly' (the name of the assembly to read) unless target is " +
            "'viewsheet'.");
      }

      boolean tableRegion = "data".equals(target) || "header".equals(target) ||
         HEADER_ROW.equals(target);
      boolean selectionRegion = isSelectionRegionTarget(target);

      if(field != null && !chartLabel && !tableRegion) {
         throw new IllegalArgumentException(
            "get_format: 'field' only applies to targets 'plotLabel', 'text', 'data', " +
            "'header' and 'headerRow'; target '" + request.target() + "' reads one format per assembly. " +
            "Omit 'field'.");
      }

      if(request.level() != null && !selectionRegion) {
         throw new IllegalArgumentException(
            "get_format: 'level' only applies to the Selection List/Tree targets 'cell', " +
            "'measureText', 'measureBar' and 'measureBarNegative'; target '" + request.target() +
            "' has no levels. Omit 'level'.");
      }

      try {
         return sessions.read(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
            Viewsheet viewsheet = rvs.getViewsheet();

            if(!sheet && viewsheet.getAssembly(assembly) == null) {
               throw new IllegalArgumentException(
                  "get_format: no assembly named '" + assembly + "' on this viewsheet.");
            }

            refuseReadTargetOnWrongAssembly(viewsheet, assembly, target);
            Map<String, Object> out = new LinkedHashMap<>();

            if(!sheet) {
               out.put("assembly", assembly);
            }

            out.put("target", displayTarget(target));

            if(chartLabel) {
               String column = chartLabelColumn(viewsheet, assembly, target, field);
               out.put("field", column);
               VSObjectFormatInfoModel model = painter.getChartRegionFormatModel(
                  rvs.getID(), user, assembly,
                  PLOT_LABEL.equals(target) ? ChartFormatConstants.PLOT_AREA :
                     ChartFormatConstants.TEXT, 0, column, PLOT_LABEL.equals(target));

               if(model == null) {
                  throw new IllegalArgumentException(
                     "get_format: chart '" + assembly + "' returned no format for target '" +
                     displayTarget(target) + "' of field '" + column + "'.");
               }

               out.put("format", toChartTextWireFormat(model));
               List<String> defined = definedRegionKeys(
                  rvs.getID(), user, assembly,
                  PLOT_LABEL.equals(target) ? ChartFormatConstants.PLOT_AREA :
                     ChartFormatConstants.TEXT, 0, column, PLOT_LABEL.equals(target));

               if(defined != null) {
                  // which keys the user stored; the rest of 'format' is the effective default
                  out.put("definedKeys", defined);
               }

               return out;
            }

            if(tableRegion || selectionRegion) {
               TableDataPath[] regionPaths = tableRegion ?
                  readRegionPaths(rvs, assembly, target, field) :
                  computeSelectionRegionPaths(rvs, assembly, target, request.level());
               readRegion(rvs, runtimeId, user, dispatcher, assembly, target, regionPaths, out);
               return out;
            }

            TableDataPath path = readPath(rvs, assembly, target);
            VSCompositeFormat own = storedFormat(rvs, assembly, path);

            if(own == null || !(own.isDefined() || own.getCSSFormat().getCSSClass() != null ||
                                own.getCSSFormat().getCSSID() != null))
            {
               out.put("format", null);
               return out;
            }

            GetVSObjectFormatEvent event = new GetVSObjectFormatEvent();
            event.setName(assembly);

            if(!OBJECT.equals(target) && !sheet) {
               event.setDataPath(path);
            }

            painter.getFormat(runtimeId, event, user, dispatcher);
            VSObjectFormatInfoModel model = null;

            for(CapturingCommandDispatcher.Command command : dispatcher.getCapturedCommands()) {
               if(command.getCommand() instanceof SetCurrentFormatCommand current) {
                  model = current.getModel();
                  break;
               }
            }

            if(model == null) {
               throw new IllegalArgumentException(
                  "get_format: no format came back for target '" + displayTarget(target) +
                  "' of " + (sheet ? "the viewsheet" : "'" + assembly + "'") + ".");
            }

            out.put("format", toStoredWireFormat(model, own));
            return out;
         });
      }
      catch(IllegalArgumentException e) {
         throw readRefusal(e);
      }
   }

   private static final String OBJECT = "object";

   /**
    * Validates a {@code get_format} target. Every {@code set_format} target is recognised, so a
    * target that exists but cannot be read gets the reason and the tool that reads it, and only a
    * target that is not a format target at all falls through to the unknown-target error.
    */
   private static String requireReadTarget(String target) {
      String name = target == null || target.isBlank() ? OBJECT : target.trim().toLowerCase();

      if("sheet".equals(name) || "dashboard".equals(name)) {
         name = VIEWSHEET;
      }

      if(OBJECT.equals(name) || "title".equals(name) || "text".equals(name) ||
         "data".equals(name) || "header".equals(name) || HEADER_ROW.equals(name) ||
         isSelectionRegionTarget(name) || VIEWSHEET.equals(name) || ACTIVE_TAB.equals(name) || isCalendarTarget(name) ||
         PLOT_LABEL.equals(name) || OPTION_TEXT.equals(name) || INPUT_LABEL_TARGET.equals(name))
      {
         return name;
      }

      if(AXIS_LABEL.equals(name) || AXIS_LABEL2.equals(name) ||
         LEGEND_TITLE_TARGET.equals(name) || LEGEND_CONTENT_TARGET.equals(name))
      {
         throw new IllegalArgumentException(
            "get_format: target '" + chartRegionDisplayName(name) + "' is not read here; " +
            "use get_chart_region_format (regions axis_labels, axis_title, legend_title, " +
            "legend_content, target_label) to read a chart's axis and legend text.");
      }

      if("field".equals(name)) {
         throw new IllegalArgumentException(
            "get_format: target 'field' cannot be read -- set_format 'field' writes one value " +
            "format to several places (axis labels, legend, data labels). Read the place you " +
            "mean instead: target 'plotLabel' with 'field' for its data labels, or " +
            "get_chart_region_format for its axis labels or legend.");
      }

      throw new IllegalArgumentException(
         "get_format 'target' must be 'object', 'title', 'viewsheet', 'activeTab', " +
         "'calendarHeader', 'calendarGrid', 'optionText', 'inputLabel', 'plotLabel', 'text', " +
         "'data', 'header', 'cell', 'measureText', 'measureBar' or 'measureBarNegative', got '" +
         target + "'.");
   }

   /** The {@code camelCase} name a caller wrote for a normalised, supported read target. */
   private static String displayTarget(String target) {
      return switch(target) {
         case ACTIVE_TAB -> "activeTab";
         case CALENDAR_HEADER -> "calendarHeader";
         case CALENDAR_GRID -> "calendarGrid";
         case OPTION_TEXT -> "optionText";
         case INPUT_LABEL_TARGET -> "inputLabel";
         case PLOT_LABEL -> "plotLabel";
         case "measuretext" -> "measureText";
         case "measurebar" -> "measureBar";
         case MEASURE_BAR_NEGATIVE -> "measureBarNegative";
         default -> target;
      };
   }

   /** The assembly-kind refusals {@code set_format} applies, so a read names the mismatch too. */
   private static void refuseReadTargetOnWrongAssembly(Viewsheet viewsheet, String assembly,
                                                       String target)
   {
      if(assembly == null) {
         return;
      }

      List<String> names = List.of(assembly);

      if("title".equals(target)) {
         refuseTitleOnUntitledAssemblies(viewsheet, names);
      }
      else if("text".equals(target)) {
         refuseTextOnNonChart(viewsheet, assembly);
      }
      else if(PLOT_LABEL.equals(target)) {
         refuseChartRegionTargetOnNonChart(viewsheet, names, target);
      }
      else if(ACTIVE_TAB.equals(target)) {
         refuseActiveTabOnNonTab(viewsheet, names);
      }
      else if(isCalendarTarget(target)) {
         refuseCalendarTargetOnNonCalendar(viewsheet, names, target);
      }
      else if(OPTION_TEXT.equals(target)) {
         refuseOptionTextOnNonOption(viewsheet, names);
      }
      else if(INPUT_LABEL_TARGET.equals(target)) {
         refuseInputLabelOnNonInput(viewsheet, names);
      }
   }

   /**
    * Reads the format stored under every path of a Table/Crosstab body or header region or a
    * Selection List/Tree region, and reports it as one format when every path agrees.
    *
    * <p>A region is many paths (one per column, band or tree level), each with its own stored
    * entry, so the answer is never silently one arbitrary path's: when the paths agree,
    * {@code format} is that format, exactly as a single-path read; when they differ,
    * {@code format} is null, {@code mixed} is true and {@code variants} lists each distinct
    * stored format with the number of paths holding it (a path with no entry of its own is the
    * variant whose format is null). When no path has an entry, {@code format} is null.
    */
   private void readRegion(RuntimeViewsheet rvs, String runtimeId, Principal user,
                           CapturingCommandDispatcher dispatcher, String assembly, String target,
                           TableDataPath[] paths, Map<String, Object> out)
      throws Exception
   {
      if(paths == null || paths.length == 0) {
         throw new IllegalArgumentException(
            "get_format: could not find any " + ("header".equals(target) || HEADER_ROW.equals(target) ? "header" : "body") +
            " cells on '" + assembly + "' to read (it has no rendered rows, or its data could " +
            "not be computed). Render or refresh the viewsheet and try again.");
      }

      Map<Map<String, Object>, Integer> counts = new LinkedHashMap<>();
      int undefined = 0;

      for(TableDataPath path : paths) {
         VSCompositeFormat own = storedFormat(rvs, assembly, path);

         if(own == null || !(own.isDefined() || own.getCSSFormat().getCSSClass() != null ||
                             own.getCSSFormat().getCSSID() != null))
         {
            undefined++;
            continue;
         }

         GetVSObjectFormatEvent event = new GetVSObjectFormatEvent();
         event.setName(assembly);
         event.setDataPath(path);
         int mark = dispatcher.getCapturedCommands().size();
         painter.getFormat(runtimeId, event, user, dispatcher);
         VSObjectFormatInfoModel model = null;
         List<CapturingCommandDispatcher.Command> captured = dispatcher.getCapturedCommands();

         for(int i = mark; i < captured.size(); i++) {
            if(captured.get(i).getCommand() instanceof SetCurrentFormatCommand current) {
               model = current.getModel();
               break;
            }
         }

         if(model == null) {
            throw new IllegalArgumentException(
               "get_format: no format came back for target '" + displayTarget(target) +
               "' of '" + assembly + "'.");
         }

         counts.merge(toStoredWireFormat(model, own), 1, Integer::sum);
      }

      if(counts.isEmpty()) {
         out.put("format", null);
         return;
      }

      if(counts.size() == 1 && undefined == 0) {
         out.put("format", counts.keySet().iterator().next());
         return;
      }

      out.put("format", null);
      out.put("mixed", true);
      List<Map<String, Object>> variants = new ArrayList<>();

      for(Map.Entry<Map<String, Object>, Integer> entry : counts.entrySet()) {
         Map<String, Object> variant = new LinkedHashMap<>();
         variant.put("format", entry.getKey());
         variant.put("pathCount", entry.getValue());
         variants.add(variant);
      }

      if(undefined > 0) {
         Map<String, Object> variant = new LinkedHashMap<>();
         variant.put("format", null);
         variant.put("pathCount", undefined);
         variants.add(variant);
      }

      out.put("variants", variants);
   }

   /** The body or header paths a Table/Crosstab read covers, optionally scoped to one field. */
   private static TableDataPath[] readRegionPaths(RuntimeViewsheet rvs, String assembly,
                                                  String target, String field)
      throws Exception
   {
      return "header".equals(target) ? computeHeaderRegionPaths(rvs, assembly, field) :
         HEADER_ROW.equals(target) ?
            computeHeaderRegionPaths(rvs, assembly, field, true) :
         computeDataRegionPaths(rvs, assembly, field, null);
   }

   /**
    * The chart column a {@code plotLabel}/{@code text} read addresses. {@code text} names its
    * field; {@code plotLabel} names one of the chart's bound measures, and when the chart has
    * several and none is named the read is refused rather than answered for an arbitrary one --
    * each measure owns its own data-label format.
    */
   private static String chartLabelColumn(Viewsheet viewsheet, String assembly, String target,
                                          String field)
   {
      if("text".equals(target)) {
         if(field == null) {
            throw new IllegalArgumentException(
               "get_format: target 'text' requires 'field' -- the column bound to the chart's " +
               "text aesthetic channel.");
         }

         return field;
      }

      String[] measures = resolvePlotLabelColumnNames(viewsheet, assembly);

      if(field == null) {
         if(measures.length == 1) {
            return measures[0];
         }

         throw new IllegalArgumentException(
            "get_format: target 'plotLabel' requires 'field' -- chart '" + assembly + "' has " +
            measures.length + " measures, each with its own data-label format: " +
            String.join(", ", measures) + ".");
      }

      if(!Arrays.asList(measures).contains(field)) {
         throw new IllegalArgumentException(
            "get_format: 'field' '" + field + "' is not a measure bound on chart '" + assembly +
            "' (bound measures: " + String.join(", ", measures) + ").");
      }

      return field;
   }

   /** The {@link TableDataPath} {@link #setFormat} writes {@code target} to. */
   private static TableDataPath readPath(RuntimeViewsheet rvs, String assembly, String target) {
      if(OBJECT.equals(target) || VIEWSHEET.equals(target)) {
         return VSAssemblyInfo.OBJECTPATH;
      }

      if("title".equals(target)) {
         return VSAssemblyInfo.TITLEPATH;
      }

      if(ACTIVE_TAB.equals(target)) {
         return TabVSAssemblyInfo.ACTIVE_TAB_PATH;
      }

      if(isCalendarTarget(target)) {
         return calendarPath(rvs, assembly, target);
      }

      if(OPTION_TEXT.equals(target)) {
         return new TableDataPath(-1, TableDataPath.DETAIL);
      }

      return new TableDataPath(-1, TableDataPath.INPUT_LABEL);
   }

   /**
    * The stored entry for {@code path}, looked up without the painter's side effects; a label's
    * format lives on the input's {@code LabelInfo}, not in the format map. Null for none.
    */
   private static VSCompositeFormat storedFormat(RuntimeViewsheet rvs, String assembly,
                                                 TableDataPath path)
   {
      Viewsheet viewsheet = rvs.getViewsheet();
      VSAssembly vsAssembly = assembly == null ? viewsheet : viewsheet.getAssembly(assembly);
      VSAssemblyInfo info = vsAssembly == null ? null : vsAssembly.getVSAssemblyInfo();

      if(info == null) {
         return null;
      }

      if(path.getType() == TableDataPath.INPUT_LABEL) {
         return info instanceof InputVSAssemblyInfo input && input.getLabelInfo() != null ?
            input.getLabelInfo().getLabelFormat() : null;
      }

      FormatInfo formatInfo = info.getFormatInfo();
      return formatInfo == null ? null : formatInfo.getFormat(path);
   }

   /** Rewords a refusal that a shared {@code set_format} helper raised as a {@code get_format} one. */
   private static IllegalArgumentException readRefusal(IllegalArgumentException e) {
      String message = e.getMessage();

      if(message == null || !message.startsWith("set_format")) {
         return e;
      }

      return new IllegalArgumentException(
         "get_format" + message.substring("set_format".length())
            .replace(" The request was not applied.", ""), e);
   }

   /**
    * {@link #toWireFormat} restricted to what {@code own} itself defines, plus the background
    * alpha. The painter's pane model carries a default for every field (border colours, alignment,
    * wrap, round corner, alpha) and inherits unset fields from the whole-object format; sending
    * those on would make a read-then-write round trip store values nobody set.
    */
   private static Map<String, Object> toStoredWireFormat(VSObjectFormatInfoModel model,
                                                         VSCompositeFormat own)
   {
      VSFormat user = own.getUserDefinedFormat();
      Map<String, Object> all = toWireFormat(model);
      all.put("backgroundAlpha", model.getBackgroundAlpha());
      Set<String> drop = new HashSet<>();

      if(!(user.isForegroundDefined() || user.isForegroundValueDefined())) {
         drop.add("color");
      }

      if(!(user.isBackgroundDefined() || user.isBackgroundValueDefined())) {
         drop.add("backgroundColor");
      }

      if(!(user.isFontDefined() || user.isFontValueDefined())) {
         drop.add("font");
      }

      if(!(user.isAlignmentDefined() || user.isAlignmentValueDefined())) {
         drop.add("align");
      }

      if(!(user.isFormatDefined() || user.isFormatValueDefined())) {
         drop.add("format");
         drop.add("formatSpec");
      }

      if(!(user.isBordersDefined() || user.isBordersValueDefined())) {
         drop.addAll(BORDER_STYLES);
      }

      if(!(user.isBorderColorsDefined() || user.isBorderColorsValueDefined())) {
         drop.addAll(List.of("borderTopColor", "borderLeftColor", "borderBottomColor",
                             "borderRightColor"));
      }

      if(!(user.isRoundCornerDefined() || user.isRoundCornerValueDefined())) {
         drop.add("roundCorner");
      }

      if(!(user.isWrappingDefined() || user.isWrappingValueDefined())) {
         drop.add("wrapText");
      }

      if(!(user.isAlphaDefined() || user.isAlphaValueDefined())) {
         drop.add("backgroundAlpha");
      }

      if(!(user.isPresenterDefined() || user.isPresenterValueDefined())) {
         drop.add("presenter");
      }
      else {
         PresenterRef ref = user.isPresenterValueDefined() ? user.getPresenterValue() :
            user.getPresenter();
         all.put("presenterProperties", PresenterPropertySupport.toWire(ref));
      }

      all.keySet().removeIf(key -> drop.contains(key) || all.get(key) == null);
      return all;
   }

   /**
    * A chart text region's format: the keys that region's reader fills, empty ones left out. The
    * value format keys are the same ones {@code set_format} takes, so a read feeds back unchanged.
    */
   private static Map<String, Object> toChartTextWireFormat(VSObjectFormatInfoModel model) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("color", model.getColor());
      out.put("backgroundColor", model.getBackgroundColor());
      out.put("backgroundAlpha", model.getBackgroundAlpha());
      out.put("font", model.getFont());
      out.put("align", model.getAlign());
      out.put("format", model.getFormat());
      out.put("formatSpec", model.getFormatSpec());
      out.put("dateSpec", model.getDateSpec());

      // the model defaults padding to true and only the padding-off variant needs to travel
      if(!model.isDurationPadZeros()) {
         out.put("durationPadZeros", false);
      }

      out.values().removeIf(value -> value == null || "".equals(value));
      return out;
   }

   /** Number of per-level measure paths an ID-hierarchy tree renders (VSSelectionBaseModel). */
   private static final int ID_MODE_MEASURE_LEVELS = 10;

   private static boolean isSelectionRegionTarget(String target) {
      return "cell".equals(target) || "measuretext".equals(target) ||
         "measurebar".equals(target) || MEASURE_BAR_NEGATIVE.equals(target);
   }

   /** Points a caller who aimed table targets at a Selection List/Tree to the right ones. */
   private static String selectionTargetsHint(VSAssembly assembly) {
      return assembly instanceof SelectionListVSAssembly ||
         assembly instanceof SelectionTreeVSAssembly ?
         " Use target 'cell' (item labels), 'measureText', 'measureBar' or " +
         "'measureBarNegative' for a Selection List/Tree's regions." : "";
   }

   /** {@code level} is meaningful only for the three Selection List/Tree region targets. */
   private static void requireLevelTarget(String target, Integer level) {
      if(level != null && !isSelectionRegionTarget(target)) {
         throw new IllegalArgumentException(
            "set_format: 'level' only applies to targets 'cell', 'measureText', 'measureBar' " +
            "and 'measureBarNegative' on a Selection List/Tree; target '" + target + "' has no " +
            "levels.");
      }
   }

   /**
    * Computes the {@code TableDataPath[]} a Selection List/Tree's {@code cell},
    * {@code measuretext} or {@code measurebar} write goes to -- the same paths the Composer's
    * Format pane writes for a selected region.
    *
    * <p>Item labels: a tree level other than the last is a folder cell
    * {@code (level, GROUP_HEADER)}; the last level and a list's only level is
    * {@code (-1, DETAIL)}. These use the two-argument {@link TableDataPath} constructor, whose
    * {@code row} flag is what the renderer reads -- the six-argument form (row=false) would write
    * a format nothing reads. An ID-hierarchy tree has one shared label format
    * ({@code (-1, DETAIL)}; {@code FormatPainterService} rewrites every other label path to it),
    * so a level above 0 is refused for {@code cell}.
    *
    * <p>Measure text and bar: {@link SelectionBaseVSAssemblyInfo#getMeasureTextPath} /
    * {@link SelectionBaseVSAssemblyInfo#getMeasureBarPath} /
    * {@link SelectionBaseVSAssemblyInfo#getMeasureNBarPath} per level, where the last tree
    * level's measure path keeps its own index (unlike its label cell).
    *
    * @param level the 0-based level, or null for every level
    * @throws IllegalArgumentException if {@code name} is not a Selection List/Tree, or
    *                                  {@code level} is outside the assembly's levels
    */
   static TableDataPath[] computeSelectionRegionPaths(RuntimeViewsheet rvs, String name,
                                                      String target, Integer level)
   {
      Viewsheet viewsheet = rvs == null ? null : rvs.getViewsheet();
      VSAssembly assembly = viewsheet == null ? null : viewsheet.getAssembly(name);

      if(!(assembly instanceof SelectionListVSAssembly) &&
         !(assembly instanceof SelectionTreeVSAssembly))
      {
         throw new IllegalArgumentException(
            "set_format: target '" + target + "' only applies to a Selection List or Selection " +
            "Tree assembly; '" + name + "' is " +
            (assembly == null ? "not found" : assembly.getClass().getSimpleName()) + "." +
            (assembly instanceof CrosstabVSAssembly || assembly instanceof TableVSAssembly ?
               " Use target 'data' or 'header' for its cells." : ""));
      }

      boolean cell = "cell".equals(target);
      SelectionTreeVSAssembly tree =
         assembly instanceof SelectionTreeVSAssembly t ? t : null;
      boolean idMode = tree != null && tree.isIDMode();
      DataRef[] refs = tree == null ? null : tree.getDataRefs();
      int treeLevels = tree == null || idMode ? 1 : refs == null ? 0 : refs.length;

      if(treeLevels == 0) {
         throw new IllegalArgumentException(
            "set_format: '" + name + "' has no tree levels bound yet, so there is no region to " +
            "format; bind its levels first.");
      }

      // An ID-mode tree has one label format but renders measures for up to 10 levels.
      int levels = idMode && !cell ? ID_MODE_MEASURE_LEVELS : treeLevels;

      if(level != null && (level < 0 || level >= levels)) {
         if(tree == null) {
            throw new IllegalArgumentException(
               "set_format: '" + name + "' is a Selection List and has no levels; omit 'level' " +
               "(or use 0), got " + level + ".");
         }

         if(idMode && cell) {
            throw new IllegalArgumentException(
               "set_format: '" + name + "' is an ID-hierarchy Selection Tree with one item-label " +
               "format shared by all levels; omit 'level' (or use 0), got " + level + ".");
         }

         throw new IllegalArgumentException(
            "set_format: level " + level + " is out of range for '" + name + "' (" + levels +
            " level" + (levels == 1 ? "" : "s") + ": 0-" + (levels - 1) + ").");
      }

      int first = level == null ? 0 : level;
      int last = level == null ? levels - 1 : level;
      TableDataPath[] paths = new TableDataPath[last - first + 1];

      for(int i = first; i <= last; i++) {
         paths[i - first] = !cell ?
            ("measuretext".equals(target) ? SelectionBaseVSAssemblyInfo.getMeasureTextPath(i) :
             MEASURE_BAR_NEGATIVE.equals(target) ? SelectionBaseVSAssemblyInfo.getMeasureNBarPath(i) :
             SelectionBaseVSAssemblyInfo.getMeasureBarPath(i)) :
            i < treeLevels - 1 ? new TableDataPath(i, TableDataPath.GROUP_HEADER) :
            new TableDataPath(-1, TableDataPath.DETAIL);
      }

      return paths;
   }

   /**
    * FormatPainterService dereferences the looked-up assembly without a null check, so an
    * unknown name would surface as a generic 500 instead of a refusal naming it (bug-79156).
    * Fails open only when the viewsheet itself cannot be resolved.
    */
   private void requireKnownAssemblies(String sessionToken, Principal user, List<String> names)
      throws Exception
   {
      RuntimeViewsheet resolved = sessions.resolve(sessionToken, user);
      Viewsheet viewsheet = resolved == null ? null : resolved.getViewsheet();

      if(viewsheet == null) {
         return;
      }

      List<String> missing = new ArrayList<>();

      for(String name : names) {
         if(viewsheet.getAssembly(name) == null) {
            missing.add("'" + name + "'");
         }
      }

      if(!missing.isEmpty()) {
         throw new IllegalArgumentException(
            "set_format: no assembly named " + String.join(", ", missing) +
            " on this viewsheet.");
      }
   }

   /**
    * Bug #79736: the dashboard's own format is reachable only for its background, which is what
    * the Composer's no-selection Format pane edits; any other key is refused by name rather than
    * written to a sheet-level format nothing reads.
    */
   private static void requireSheetFormatKeys(Set<String> keys) {
      if(keys == null) {
         return;
      }

      List<String> unsupported = keys.stream()
         .filter(k -> !"backgroundColor".equals(k) && !"backgroundAlpha".equals(k)).toList();

      if(!unsupported.isEmpty()) {
         throw new IllegalArgumentException(
            "set_format: target 'viewsheet' supports only 'backgroundColor' and " +
            "'backgroundAlpha'; got " + unsupported + ". The request was not applied.");
      }
   }

   /** Warns when the viewsheet's stored background does not match what was just written. */
   private static void readBackSheetBackground(RuntimeViewsheet rvs,
                                               VSObjectFormatInfoModel requested,
                                               Set<String> warnings)
   {
      Viewsheet viewsheet = rvs == null ? null : rvs.getViewsheet();
      FormatInfo formatInfo = viewsheet == null ? null :
         viewsheet.getVSAssemblyInfo().getFormatInfo();
      VSCompositeFormat stored = formatInfo == null ? null :
         formatInfo.getFormat(VSAssemblyInfo.OBJECTPATH);
      VSFormat user = stored == null ? null : stored.getUserDefinedFormat();
      String background = user == null ? null : user.getBackgroundValue();

      if(requested != null && requested.getBackgroundColor() != null &&
         !requested.getBackgroundColor().equalsIgnoreCase(background == null ? "" : background))
      {
         warnings.add("set_format: requested viewsheet background " +
                      requested.getBackgroundColor() + ", but the sheet stored " +
                      (background == null ? "no background" : background) + ".");
      }
   }

   /** Bug 76325 item 3: distinguishes a chart's own title from its whole-object format. */
   private static String requireTarget(String target) {
      String name = target == null || target.isBlank() ? "object" : target.trim().toLowerCase();

      if("sheet".equals(name) || "dashboard".equals(name)) {
         name = VIEWSHEET;
      }

      if(!"object".equals(name) && !"title".equals(name) && !"text".equals(name) &&
         !VIEWSHEET.equals(name) &&
         !"data".equals(name) && !"header".equals(name) && !HEADER_ROW.equals(name) &&
         !"field".equals(name) &&
         !isCalendarTarget(name) && !isSelectionRegionTarget(name) && !ACTIVE_TAB.equals(name) &&
         !isChartRegionTarget(name) && !OPTION_TEXT.equals(name) &&
         !INPUT_LABEL_TARGET.equals(name))
      {
         throw new IllegalArgumentException(
            "set_format 'target' must be 'object', 'title', 'text', 'data', 'header', 'headerRow', " +
            "'field', " +
            "'cell', 'measureText', 'measureBar', 'measureBarNegative', 'calendarHeader', " +
            "'calendarGrid', 'activeTab', 'axisLabel', 'axisLabel2', 'legendTitle', " +
            "'legendContent', 'plotLabel', 'optionText', 'inputLabel' or 'viewsheet', got '" +
            target + "'. 'viewsheet' formats the dashboard itself (its background colour and " +
            "alpha) and takes no 'assemblies'. 'cell', 'measureText', 'measureBar' and " +
            "'measureBarNegative' format a Selection List/Tree's item labels, measure numbers, " +
            "positive measure bar and negative measure bar separately (optional 'level' picks " +
            "one tree level). 'calendarHeader' " +
            "formats a Calendar's month/year header text; 'calendarGrid' formats its date grid " +
            "(month grid in month view, year grid in year view). 'activeTab' formats only a " +
            "Tab's currently selected tab (Tab only; 'object' on a Tab recolors every tab). " +
            "'axisLabel'/'axisLabel2' format a chart's primary/secondary value-axis tick " +
            "labels; 'legendTitle'/'legendContent' format its legend title/entries; " +
            "'plotLabel' formats its plot-area data labels — chart only. 'optionText' formats " +
            "a CheckBox or RadioButton's option labels. 'inputLabel' formats the label of a " +
            "Text Input, Combo Box, Check Box, Radio Button, Slider or Spinner. " +
            "'object' (the " +
            "default) formats the whole " +
            "assembly, including — for a chart — the font and colour that unstyled axis " +
            "titles and tick labels fall back to (not their number/date format: use 'field' " +
            "for that). 'field' sets one chart field's value format wherever it renders (axis " +
            "labels, legend, data labels) — requires 'field'. " +
            "'title' formats only that assembly's own title-bar text; for a chart's " +
            "x/y axis titles, use set_chart_region_properties with region 'title' instead. " +
            "'text' formats a single chart's text-aesthetic-bound field (its data labels) — " +
            "requires 'field'. 'data' formats a Crosstab or Table's body cells per cell; " +
            "'header' does the same for its header (row/column dimension label) cells; " +
            "'headerRow' formats only a Crosstab's header band -- every header row above the " +
            "data, not the row labels or the stacked measure-name labels under them. A " +
            "whole-object 'color' you set yourself takes precedence over the table style's " +
            "text colour on header and body text; use 'data'/'header' to scope a colour, or " +
            "for background/border/alignment overrides when a table style applies.");
      }

      return name;
   }

   private final ViewsheetSessionService sessions;
   private final FormatPainterServiceProxy painter;
   private final CalcTableService calcService;
   private final VSWizardBindingHandler bindingHandler;
}
