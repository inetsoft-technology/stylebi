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

import inetsoft.web.composer.model.vs.*;

import java.util.*;

/**
 * Short names for the deep dialog-model paths.
 *
 * <p>Setting one boolean on a gauge otherwise means writing
 * {@code gaugeGeneralPaneModel.outputGeneralPaneModel.generalPropPaneModel.basicGeneralPaneModel.visible}.
 * That depth is the entire reason this layer exists.
 *
 * <p>Two invariants hold this honest:
 *
 * <ol>
 *   <li><b>Every declared alias resolves.</b> {@code PropertyAliasesTest} reflects over this
 *       registry and asserts each path exists on its model class. When the composer renames a
 *       pane field the build breaks rather than production.</li>
 *   <li><b>Aliases never widen the surface.</b> An alias is only ever a shorter name for a
 *       path that already exists — nothing here computes, combines, or defaults a value. That
 *       would put property semantics in two places, which is the drift this design prevents.</li>
 * </ol>
 *
 * <p>Resolution order is exact alias → raw dotted path → error. A key that is neither is never
 * dropped.
 */
public final class PropertyAliases {
   /** The viewsheet's own property vocabulary. Not "viewsheet" -- see the register call below. */
   public static final String SHEET = "sheet";

   /** One assembly type's dialog model and its alias vocabulary. */
   public record TypeAliases(String assemblyType, Class<?> modelClass,
                             Map<String, String> aliases) {}

   /** The one chart pane with no scalar write path at all; see {@link #chartWriteRefusal}. */
   private static final String TARGET_LINES_PANE = "chartTargetLinesPaneModel";

   /**
    * The chart line pane's read-only capability flags — what the dialog uses to decide which
    * controls to <i>show</i>, not what any of them is set to.
    *
    * <p>{@code ChartLinePaneModel} recomputes every one of these from the chart type on each read
    * ({@code initPlotComVisible}, {@code getPlotComsEnable}, and the constructor's own tail), and
    * {@code updateChartLinePaneModel} writes none of them anywhere. A write therefore could not
    * work even in principle: it lands on a field the next read overwrites. They stay in the
    * vocabulary because reading them is genuinely useful — a caller learns that a treemap has no
    * grid lines to configure — but writing one is refused rather than accepted and lost.
    *
    * <p>Note which name is <b>not</b> here: {@code facetGrid} is the real setting and is applied.
    * Only {@code facetGridVisible}, the flag saying whether the control appears, is refused.
    */
   private static final Set<String> CHART_READ_ONLY_FLAGS = Set.of(
      "gridLineVisible", "innerLineVisible", "trendLineVisible", "facetGridVisible",
      "facetGridEnabled", "projectForwardEnabled", "lineTabVisible",
      // chartAdvancedPaneModel's own capability flags: recomputed from the chart type/embedding
      // on every read (ChartAdvancedPaneModel's constructor and ChartPropertyDialogService's
      // getChartPropertyDialogModel0), never consulted by updateChartAdvancedPaneModel. Same
      // shape as the line-pane flags above -- a write reports success and changes nothing.
      "adhocVisible", "glossyEffectSupported", "sortOthersLastEnabled",
      // rankPerGroupLabel is a derived display string (ChartAdvancedPaneModel.getRankPerGroupLabel,
      // computed in the constructor from the chart's ranking state) that
      // updateChartAdvancedPaneModel never reads back -- same "readable, not writable" shape as
      // projectForwardEnabled below.
      "rankPerGroupLabel",
      // chartPlotOptionsPaneModel's own capability/derived flags -- ChartPlotOptionsPaneModel's
      // constructor computes each from the chart type, and updateChartPlotOptionsPaneModel never
      // reads any of them back. Their real, writable siblings (showValues, stackValues, ...) are
      // aliased above; only the derived flag for each is refused here.
      "alphaEnabled", "showValuesVisible", "showValuesEnabled", "stackValuesVisible",
      "stackValuesEnabled", "showReferenceLineVisible", "keepElementInPlotVisible",
      "bandingXVisible", "bandingXColorEnabled", "bandingXSizeEnabled", "bandingYVisible",
      "bandingYColorEnabled", "bandingYSizeEnabled", "backgroundEnabled", "showPointsVisible",
      "showPointsLabel", "explodedPieVisible", "fillTimeVisible", "fillGapWithDashVisible",
      "polygonColorVisible", "hasXDimension", "hasYDimension", "mapEmptyColorVisible",
      "borderColorVisible", "paretoLineColorVisible", "webMapVisible", "mapPolygon",
      "contourEnabled", "includeParentLabelsVisible", "applyAestheticsToSourceVisible",
      "wordCloud", "barCornerRadiusVisible", "barRoundAllCornersVisible");

   /**
    * Fields no selection/slider apply method reads back, shared by all four types: the capability
    * flags the dialog uses to decide which controls to show, the Editable/Shadow leftovers on
    * {@code basicGeneralPaneModel}, and {@code sizePositionPaneModel}'s container/scaleVertical.
    */
   private static final List<String> COMMON_SELECTION_DEAD = List.of(
      "basicGeneralPaneModel.editable", "basicGeneralPaneModel.nameEditable",
      "basicGeneralPaneModel.objectNames", "basicGeneralPaneModel.shadow",
      "basicGeneralPaneModel.showEditableCheckbox", "basicGeneralPaneModel.showEnabledCheckbox",
      "basicGeneralPaneModel.showRefreshCheckbox", "basicGeneralPaneModel.showShadowCheckbox",
      "generalPropPaneModel.popLocation", "generalPropPaneModel.showEnabledGroup",
      "generalPropPaneModel.showSubmitCheckbox");

   private static Set<String> deadSet(String... specific) {
      Set<String> set = new LinkedHashSet<>(COMMON_SELECTION_DEAD);
      set.addAll(List.of(specific));
      return Collections.unmodifiableSet(set);
   }

   /** List/tree: the shared selection dead set plus the type's own. */
   private static Set<String> selectionDead(String... specific) {
      Set<String> set = new LinkedHashSet<>(deadSet(specific));
      set.add("generalPropPaneModel.submitOnChange");
      set.add("selectionGeneralPaneModel.inSelectionContainer");
      set.add("selectionGeneralPaneModel.showNonContainerProps");
      return Collections.unmodifiableSet(set);
   }

   private static final String EDITABLE = "basicGeneralPaneModel.editable";
   private static final List<String> DATE_FORMAT_DEAD = List.of(
      "dataInputPaneModel.queryDateFormat", "dataInputPaneModel.dateFormatPattern");
   private static final List<String> CALENDAR_EDITOR_DEAD = List.of(
      "comboBoxEditorModel.calendar", "comboBoxEditorModel.serverTZ",
      "comboBoxEditorModel.minDate", "comboBoxEditorModel.maxDate",
      "comboBoxEditorModel.defaultValue");
   private static final String SELECT_FIRST_ITEM = "listValuesPaneModel.selectFirstItem";

   /**
    * Table and crosstab fields with a getter/setter pair, populated on every GET, that the
    * matching set*PropertyModel apply method never reads back. Confirmed by reading
    * {@code TableViewPropertyDialogService}/{@code CrosstabPropertyDialogService}'s apply
    * methods in full: {@code shadow}/{@code editable} (on the shared
    * {@code basicGeneralPaneModel}, inherited from the outputGeneral() shape but never applied
    * for a data assembly -- see {@link #dataGeneral}), {@code container} (VSDialogService's
    * setAssemblySize/setAssemblyPosition never call isContainer()), {@code cellHeight} (bug
    * #76871 -- {@code SizePositionPaneModel.cellHeight} is genuinely live for
    * SelectionList/SelectionTree/CheckBox/RadioButton, but neither dialog service's apply method
    * ever calls {@code getCellHeight()}, because a plain Table/Crosstab has no such concept on
    * {@code TableVSAssemblyInfo}/{@code CrosstabVSAssemblyInfo} for it to land on), {@code
    * scaleVertical} (bug #76883 -- same shape as {@code cellHeight}: genuinely live for Text via
    * {@code TextPropertyDialogService}/{@code TextVSAssemblyInfo}, but neither Table's nor
    * Crosstab's apply method ever calls {@code isScaleVertical()}), and the type-specific
    * capability flags below. {@code calctable} (bug #76895) shares the same
    * {@code cellHeight}/{@code scaleVertical} dead-field shape via its own
    * {@code sizePosition(aliases, "tableViewGeneralPaneModel")} registration in
    * {@link #calcTable}: {@code CalcTableVSAssemblyInfo} has no such concept to land on either,
    * and {@code CalcTablePropertyDialogService}'s apply method never reads either field back.
    */
   private static final Map<String, Set<String>> DEAD_FIELDS = withFormOutputDeadFields(Map.of(
      "table", Set.of("shadow", "editable", "shrinkEnabled", "formVisible"),
      // maxRows (bug #80397): CrosstabPropertyDialogService and CalcTablePropertyDialogService
      // only call setShowMaxRows(false) and never read getMaxRows back (the Composer dialog hides
      // the field), so a write was stored on the pane model and discarded.
      "crosstab", Set.of("shadow", "editable", "crosstabInfoNull",
                         "sortOthersLastEnabled", "dateComparisonSupport",
                         "tableViewGeneralPaneModel.maxRows"),
      "calctable", Set.of("tableViewGeneralPaneModel.maxRows"),
      // groupcontainer (bug #77028): `enabled` here resolves to
      // groupContainerGeneralPane.generalPropPane.enabled (GeneralPropPaneModel.enabled) -- live
      // for most dataGeneral()/outputGeneral() types, but GroupContainerPropertyDialogService's
      // apply method (setGroupContainerPropertyDialogModel) never reads it back, and its own
      // getGroupContainerPropertyDialogModel() explicitly sets showEnabledGroup(false), so the
      // native Composer UI never even renders the Enabled checkbox for this type
      // (general-prop-pane.component.html gates the whole control on *ngIf="showEnabledGroup").
      // width/height (bug #78901): the same apply method reads only left/top of its
      // sizePositionPaneModel, and layout re-derives the size as the bounding box of the members
      // (GroupContainerVSAssembly.updateGridSize); the Composer dialog hides both fields.
      // The same apply method also never reads back the dialog's capability flags and the
      // Editable/Shadow leftovers (bug #81420), listed as the selection types list them. Its
      // general pane accessor has no "Model" suffix, so the generalPropPane entries are its own.
      "groupcontainer", deadSet("enabled", "width", "height",
                                "generalPropPane.popLocation", "generalPropPane.showEnabledGroup",
                                "generalPropPane.showSubmitCheckbox",
                                "generalPropPane.submitOnChange"),
      // Tab (bug #81420): setTabPropertyDialogModel reads enabled, primary, visible, name, the two
      // tab lists, bottomTabs, script, size and position -- nothing else of the dialog. The
      // submit/pop/editable capability flags on the shared general panes are never read back.
      "tab", deadSet("generalPropPaneModel.submitOnChange"),
      // Selection list/tree, range slider and plain slider (bug #78566). An entry here is a
      // path suffix (see deadFieldWriteRefusal), because the short alias vocabulary expresses
      // "dead" only by omission and a raw dotted path reaches the same field regardless. Each
      // set was read off the type's apply method (SelectionListPropertyDialogService,
      // SelectionTreePropertyDialogService, RangeSliderPropertyDialogService,
      // VSInputService.setSliderPropertyDialogModel); a field only enters it when that method
      // never reads it back. The pane-model exhaustiveness test in PropertyAliasesTest forces
      // every other leaf to be classified live there.
      "selectionlist", selectionDead(
         "selectionGeneralPaneModel.singleSelectionLevels",
         "selectionListPaneModel.grayedOutFields"),
      "selectiontree", selectionDead(
         "selectionTreePaneModel.grayedOutFields",
         "selectionTreePaneModel.modelSource"),
      "timeslider", deadSet(
         "rangeSliderGeneralPaneModel.generalPropPaneModel.submitOnChange",
         "rangeSliderGeneralPaneModel.inSelectionContainer",
         "rangeSliderAdvancedPaneModel.sliderLabelPaneModel.label",
         "rangeSliderAdvancedPaneModel.sliderLabelPaneModel.showLabel",
         "rangeSliderDataPaneModel.grayedOutFields",
         "rangeSliderDataPaneModel.assemblySource"),
      "slider", deadSet(
         "sliderAdvancedPaneModel.sliderLabelPaneModel.showLabel",
         "sliderGeneralPaneModel.sizePositionPaneModel.titleHeight",
         "dataInputPaneModel.dateFormatPattern",
         "dataInputPaneModel.defaultValue",
         "dataInputPaneModel.queryDateFormat",
         "dataInputPaneModel.tableLabel"),
      // Embedded viewsheet assembly (bug #80150). The model has no prefix, so these are whole
      // paths (deadFieldWriteRefusal matches `equals || endsWith("." + entry)`). Read off
      // ViewsheetObjectPropertyDialogService.setViewsheetPropertyModel, which applies only name,
      // visible, primary, script, size and position: the Enabled control is hidden in the dialog
      // (showEnabledGroup false) and never read back, so are submitOnChange, locked (a Viewsheet
      // is not a LockableVSAssembly) and titleHeight. width/height ARE written by the setter but
      // the embedded size is re-derived from the child dashboard on every layout
      // (Viewsheet.layout), see deadFieldWriteRefusal for the message.
      "viewsheet", deadSet(
         "generalPropPaneModel.enabled",
         "generalPropPaneModel.submitOnChange",
         "sizePositionPaneModel.width",
         "sizePositionPaneModel.height",
         "sizePositionPaneModel.locked",
         "sizePositionPaneModel.titleHeight")));

   /**
    * Which of the {@link #DEAD_FIELDS} entries carry the "the Composer shows it for X only"
    * sentence in the refusal, keyed by entry. Only entries whose only live type is known and
    * unambiguous are listed, so the hint is always true of every type that refuses the entry.
    */
   private static final Map<String, String> DEAD_FIELD_HINTS;

   static {
      Map<String, String> hints = new LinkedHashMap<>();

      for(String entry : DATE_FORMAT_DEAD) {
         hints.put(entry, "Format Date Values Sent to Query is applied for a ComboBox only.");
      }

      for(String entry : CALENDAR_EDITOR_DEAD) {
         hints.put(entry, "The calendar, time zone, date bound and default value settings are " +
                   "applied for a ComboBox only.");
      }

      hints.put(EDITABLE, "Editable is applied for a ComboBox only.");
      hints.put(SELECT_FIRST_ITEM, "Select First Item on Dashboard Load is applied for a " +
                "CheckBox only.");
      DEAD_FIELD_HINTS = Collections.unmodifiableMap(hints);
   }

   /**
    * Adds the fields the Form/Output dialogs show for one input type but whose apply methods
    * ignore on the others (bug #80464). Each was read off {@code VSInputService}: Editable,
    * Format Date Values Sent to Query and its pattern are ComboBox-only reads; the
    * calendar/server time zone/min/max date/default value editor fields are ComboBox-only
    * writes (the CheckBox and RadioButton {@code setListValues} never call them); Select First
    * Item is a CheckBox-only write. Slider already has its set above.
    */
   private static Map<String, Set<String>> withFormOutputDeadFields(
      Map<String, Set<String>> base)
   {
      Map<String, Set<String>> map = new LinkedHashMap<>(base);

      for(String type : List.of("gauge", "text", "image")) {
         map.put(type, Set.of(EDITABLE));
      }

      for(String type : List.of("spinner", "textinput")) {
         Set<String> dead = new LinkedHashSet<>(List.of(EDITABLE));
         dead.addAll(DATE_FORMAT_DEAD);
         map.put(type, Collections.unmodifiableSet(dead));
      }

      for(String type : List.of("checkbox", "radiobutton")) {
         Set<String> dead = new LinkedHashSet<>(List.of(EDITABLE));
         dead.addAll(DATE_FORMAT_DEAD);
         dead.addAll(CALENDAR_EDITOR_DEAD);

         if("radiobutton".equals(type)) {
            dead.add(SELECT_FIRST_ITEM);
         }

         map.put(type, Collections.unmodifiableSet(dead));
      }

      map.put("combobox", Set.of(SELECT_FIRST_ITEM));
      return Collections.unmodifiableMap(map);
   }

   /**
    * Per-field liveness of the shared {@code SizePositionPaneModel} (bugs #76871, #76883, #76895,
    * #78573). Every type that registers {@link #sizePosition} gets these getter/setter pairs, but
    * only the types listed here have an apply method that reads the field back: scaleVertical
    * only in {@code TextPropertyDialogService}; cellHeight only in the selection list/tree
    * services and {@code VSInputService} (checkbox, radiobutton); container has no consumer.
    * Keyed by field, not by type, so a newly registered type is refused by default.
    */
   private static final Map<String, Set<String>> SIZE_POSITION_LIVE_TYPES = Map.of(
      "scaleVertical", Set.of("text"),
      // Read back by the apply methods of exactly these types (bug #80464): CalcTable, Calendar,
      // Chart (outside the viewer), Crosstab, SelectionContainer/List/Tree, Table,
      // CheckBox/RadioButton (VSInputService) and RangeSlider (only when > 0). Gauge, text,
      // image, combobox, spinner, textinput, tab, group container, shapes and submit ignore it.
      "titleHeight", Set.of("calctable", "calendar", "chart", "crosstab", "selectioncontainer",
                            "selectionlist", "selectiontree", "table", "timeslider", "checkbox",
                            "radiobutton"),
      "cellHeight", Set.of("selectionlist", "selectiontree", "checkbox", "radiobutton"),
      "container", Set.of());

   /**
    * textinput/combobox/slider/spinner/checkbox/radiobutton's {@code dataInputPaneModel.variable}
    * (bug #76530, extended to checkbox/radiobutton by bug #76551): has a real getter/setter,
    * populated correctly on every read from the persisted
    * {@code InputVSAssemblyInfo.isVariable()} -- but every one of these six types' setters
    * derives the real, persisted flag solely from whether {@code dataInputPaneModel.table} (after
    * {@code VSInputService.resolveInputTableBinding}'s normalization) is shaped
    * {@code "$(varName)"}. The client's own boolean here is never read back on write, for any of
    * the six. Unlike a plain {@link #DEAD_FIELDS} entry, a write here is not refused
    * unconditionally -- see {@code AssemblyPropertyService.requireVariableFlagAchievable}, which
    * this set only marks as needing that check, because whether the write is actually honored
    * depends on the resulting table binding, not on the field alone. CheckBox and RadioButton used
    * to be deliberately absent here (their setters read {@code dataInputPaneModel.isVariable()}
    * directly), but bug #76551's fix made their {@code VSInputService} setters derive-not-trust
    * the same way the original four already did, so they now belong in this set too.
    */
   private static final Set<String> VARIABLE_FLAG_DERIVED_TYPES =
      Set.of("textinput", "combobox", "slider", "spinner", "checkbox", "radiobutton");

   /**
    * The three types registered through the shared {@link #listInput} helper -- used by
    * {@code AssemblyPropertyService} to scope its {@code embedded} auto-derivation (Redmine
    * #76699/VFO-016) to exactly the types whose {@code labels}/{@code values}/{@code embedded}
    * path shape {@code listInput} produces.
    */
   private static final Set<String> LIST_INPUT_TYPES =
      Set.of("checkbox", "combobox", "radiobutton");

   /**
    * The three types registered through the shared {@link #dataOutput} helper -- used by
    * {@code AssemblyPropertyService} to scope its {@code columnType} re-derivation (bug #77028) to
    * exactly the types that share {@code dataOutputPaneModel}.
    */
   private static final Set<String> DATA_OUTPUT_TYPES = Set.of("gauge", "text", "image");

   /**
    * {@code refresh} is aliased through the shared {@link #basicGeneral} helper because it is
    * genuinely applied for the input assemblies (checkbox/combobox/radiobutton/slider/spinner/
    * textinput, via {@code VSInputService}) and for submit (via
    * {@code SubmitPropertyDialogService}). It is not applied at all for the remaining types
    * reached through {@link #basicGeneral} (via {@link #outputGeneral}/{@link #dataGeneral}) or
    * the direct {@link #groupContainer} call -- their apply methods never call
    * {@code basicGeneralPaneModel.isRefresh()} back. Confirmed by exhaustive grep for
    * {@code isRefresh()}/{@code setRefresh(}/{@code getRefreshValue} across
    * {@code core/src/main/java}: the only hits are the seven live types above (six routed through
    * {@code VSInputService}, plus submit via {@code SubmitPropertyDialogService}). Independently
    * confirmed by the native Composer UI itself never rendering the Refresh checkbox for any of
    * these types -- {@code basic-general-pane.component.html}'s Refresh control is gated on
    * {@code BasicGeneralPaneModel.showRefreshCheckbox}, which only the seven live types' own
    * model classes ever set {@code true} (bug #77028). Refused here by type rather than removed
    * from the shared helper, which would also remove it from the types where it is real.
    */
   private static final Set<String> REFRESH_DEAD_TYPES =
      Set.of("table", "crosstab", "text", "selectionlist", "chart", "gauge", "image",
             "selectiontree", "timeslider", "calendar", "tab", "calctable", "groupcontainer",
             "selectioncontainer", "viewsheet");

   /**
    * Human-readable captions for the handful of aliases whose own name carries no lexical
    * connection to what the Composer UI actually calls the control it backs (bug #76809, VTB-017:
    * {@code primary} was present, unfiltered, and already settable the whole time -- the defect
    * was that nothing in {@code list_assembly_properties}'/{@code get_assembly_properties}'s
    * output let a caller searching by the UI's own words ever find it). Keyed by alias name, not
    * by assembly type, because {@link #basicGeneral}/{@link #shapeGeneral} share a single meaning
    * for {@code primary} (backed by the same {@code VSAssemblyInfo.isPrimary()}/{@code
    * setPrimary()}) across every assembly type that registers it. An alias with no entry here has
    * no better caption than its own name; this is deliberately not exhaustive across the file's
    * 15+ alias tables -- see the class comment for the scope this covers.
    */
   private static final Map<String, String> LABELS = withChartGridLabels(Map.of(
      // BasicGeneralPaneModel.primary / VSAssemblyInfo.isPrimary()/setPrimary(). The Composer
      // checkbox is captioned "Visible in External Dashboards" (the portal's srinter.properties
      // rebrands the source key "Visible in External Viewsheets"; bug #81681 reporter's UI shows
      // the rebranded caption, which is what a caller searching by UI words will use).
      "primary", "Visible in External Dashboards",
      // TextPaneModel.url / TextVSAssemblyInfo.isUrl()/setUrl() (bug #76929). Its own name has no
      // lexical connection to the Composer's own caption for the checkbox --
      // text-pane.component.html's `_#(Embed content from URL)` -- the same category of gap
      // "primary" fixed above.
      "embedUrl", "Embed content from URL",
      // DataOutputPaneModel.num: the N of Nth*/the P of PthPercentile, captioned "N/P" in
      // data-output-pane (bug #80464). Not lexically related to "num".
      "nthOperand", "N or P (N for an Nth formula, P for PthPercentile)",
      // dataInputPaneModel.table: the write-back "Target" tree of data-input-pane, as opposed to
      // the list's own "table" query (bug #80464).
      "writeBackTable", "Target",
      // textinput-column-option-pane's text-editor caption, shared by Text and Password
      // (bug #80464).
      "textPattern", "Pattern Check",
      "passwordPattern", "Pattern Check"));

   /**
    * Chart Line tab X/Y grid lines (bug #80397). ChartLinePaneModel.updatePlotXYGird writes the
    * x* values to the plot's Y axis (and vice versa) when the chart is inverted, so the caption
    * names the screen lines each draws (x: vertical, y: horizontal), not the rotated plot axis.
    * Added here because {@code Map.of} in {@link #LABELS} would pass the 10-pair limit.
    */
   private static Map<String, String> withChartGridLabels(Map<String, String> base) {
      Map<String, String> labels = new LinkedHashMap<>(base);
      // Bug #81544: Selection List/Tree General pane captions (selection-general-pane).
      labels.put("quickSwitchAllowed", "Allow toggle between single and multi-selection");
      labels.put("selectFirstItem", "Select First Item on Dashboard Load");
      // Bug #81681: Table/Crosstab/CalcTable Advanced tab captions (table-, crosstab- and
      // calc-table-advanced-pane.component.html). Names that are not the caption.
      labels.put("calculateTotal", "Compute Trend and Comparison for Totals");
      labels.put("enableAdhoc", "Enable Ad Hoc Editing");
      labels.put("fillBlankWithZero", "Fill Blank Cell With Zero");
      labels.put("summarySideBySide", "Summary Cells Side By Side");
      labels.put("shrink", "Shrink To Fit");
      labels.put("mergeSpan", "Merge Expanded Cells");
      labels.put("sortOthersLast", "Sort Others Last");
      labels.put("form", "Enable Table Editing");
      labels.put("writeBack", "Write Back to Storage");
      labels.put("insert", "Add Rows");
      labels.put("del", "Delete Rows");
      labels.put("edit", "Edit Rows");
      labels.put("headerRowCount", "Header Rows");
      labels.put("headerColCount", "Header Columns");
      labels.put("trailerRowCount", "Trailer Rows");
      labels.put("trailerColCount", "Trailer Columns");
      labels.put("tipOnClick", "On Click Only");
      // Bug #81681 (feedback): the rest of the Data Tip View group of the shared tip-pane
      // (tip-pane.component.html). tipView/tipOption/flyOverViews/flyOnClick name one control
      // each on every assembly that aliases them; "alpha" is path-labelled, see PATH_LABELS.
      labels.put("tipOption", "Data Tip View (checked: show a data tip view instead of the tooltip)");
      labels.put("tipView", "Data Tip View (the component shown as the data tip; None for no view)");
      labels.put("tipAlpha", "Alpha (of the Data Tip View popup)");
      labels.put("flyOverViews", "Flyover (the listed components are filtered to the hovered mark of this assembly; to the clicked mark when On Click Only is set)");
      labels.put("flyOnClick", "On Click Only (Flyover)");
      labels.put("xGridLineStyle", "X Grid Line Style (the vertical grid lines, on any chart orientation)");
      labels.put("xGridLineColor", "X Grid Line Color (the vertical grid lines, on any chart orientation)");
      labels.put("yGridLineStyle", "Y Grid Line Style (the horizontal grid lines, on any chart orientation)");
      labels.put("yGridLineColor", "Y Grid Line Color (the horizontal grid lines, on any chart orientation)");
      // Bug #81419: names that are not the dialog captions.
      labels.put("drillEnabled", "Enable Drilling");
      labels.put("dateComparisonEnabled", "Enable Date Comparison");
      labels.put("combinedTip", "Combine tooltip (line chart, default tooltip mode)");
      labels.put("staticImage", "Select an Image (the static image)");
      labels.put("staticImageAlpha", "Static image alpha (not the popup's alpha)");
      // Bug #81537: List Values > Query > Edit dialog of the three list inputs.
      labels.put("valueColumn", "Value column (the column submitted; column is the Label column)");
      // Bug #81553: Range Slider Properties > Advanced > Options captions (range-slider-size-pane).
      labels.put("length", "Slider Size");
      labels.put("rangeSize", "Minimum Increment");
      labels.put("maxRangeSize", "Maximum Increment");
      labels.put("applySelectionDisabled",
                 "Apply Selection is UNCHECKED when true (inverse of the Apply Selection checkbox)");
      // Bug #83617: Selection List/Tree, Calendar and Range Slider captions that were still null.
      // Each alias below names one control with one caption on every type that aliases it
      // (selection-general-pane, selection-measure-pane, calendar-advanced-pane,
      // range-slider-size-pane, slider-label-pane).
      labels.put("showType", "Show as (list or dropdown)");
      labels.put("listHeight", "Height (rows shown in the open dropdown; only when Show as is Dropdown)");
      labels.put("singleSelection", "Single Selection");
      labels.put("daySelection", "Day Selection");
      labels.put("submitOnChange", "Submit on Change");
      labels.put("suppressBlank", "Suppress Blank");
      labels.put("measure", "Measure");
      labels.put("formula", "Aggregate (the measure's aggregate formula)");
      labels.put("showText", "Text (Measure: show the measure value as text)");
      labels.put("showBar", "Bar (Measure: show the measure value as a bar)");
      labels.put("logScale", "Logarithmic Scale");
      labels.put("upperInclusive", "Upper Bound Inclusive");
      labels.put("tick", "Tick (Show Labels)");
      labels.put("currentValue", "Current Value (Show Labels)");
      labels.put("showMin", "Minimum (Show Labels)");
      labels.put("showMax", "Maximum (Show Labels)");
      // Bug #83617 (feedback): General / Data / Advanced captions for every assembly type, taken
      // from the Composer dialogs' own _#() strings. Where one alias has two captions (a table
      // under Data Input is "Target", min/max on a slider vs a calendar) PATH_LABELS overrides.
      labels.put("name", "Name");
      labels.put("visible", "Visible");
      labels.put("enabled", "Enabled");
      labels.put("refresh", "Refresh Viewsheet after Submit");
      labels.put("editable", "Editable");
      labels.put("title", "Title");
      labels.put("titleVisible", "Title Visible");
      labels.put("titleHeight", "Title Height");
      labels.put("top", "Top");
      labels.put("left", "Left");
      labels.put("width", "Width");
      labels.put("height", "Height");
      labels.put("cellHeight", "Cell Height");
      labels.put("scaleVertical", "Scale vertically when scaling to screen");
      labels.put("paddingTop", "Padding Top");
      labels.put("paddingLeft", "Padding Left");
      labels.put("paddingBottom", "Padding Bottom");
      labels.put("paddingRight", "Padding Right");
      labels.put("shadow", "Shadow");
      labels.put("shadowApply", "Shadow Apply");
      labels.put("shadowColor", "Shadow Color");
      labels.put("shadowAlpha", "Shadow Opacity");
      labels.put("shadowDirection", "Shadow Direction");
      labels.put("shadowDistance", "Shadow Distance");
      labels.put("shadowBlur", "Shadow Blur");
      labels.put("tooltip", "Tooltip (Customize: the custom tooltip text)");
      labels.put("tooltipVisible", "Tooltip");
      labels.put("tooltipMode", "Tooltip (Customize: default or custom tooltip)");
      labels.put("popComponent", "Pop Component");
      labels.put("popLocation", "Pop Location");
      labels.put("table", "Table");
      labels.put("column", "Column");
      labels.put("aggregate", "Aggregate");
      labels.put("with", "With");
      labels.put("columnValue", "Column");
      labels.put("rowValue", "Row");
      labels.put("writeBackColumn", "Column");
      labels.put("writeBackRow", "Row");
      labels.put("writeBackDirectly", "Write Back to Storage");
      labels.put("increment", "Increment");
      labels.put("snap", "Snap to Increment");
      labels.put("sortType", "Sort");
      labels.put("viewMode", "View Mode");
      labels.put("alpha", "Alpha (element opacity, not the Data Tip View popup's alpha)");
      labels.put("autoSize", "Auto Size");
      labels.put("text", "Text");
      labels.put("scaleImage", "Scale Image");
      labels.put("maintainAspectRatio", "Maintain Aspect Ratio");
      labels.put("tile", "Tile");
      labels.put("cellGridTop", "Scale Cell Grid: Top");
      labels.put("cellGridLeft", "Scale Cell Grid: Left");
      labels.put("cellGridBottom", "Scale Cell Grid: Bottom");
      labels.put("cellGridRight", "Scale Cell Grid: Right");
      labels.put("dynamicImage", "Dynamic Image");
      labels.put("showValues", "Show Values");
      labels.put("stackValues", "Stack Value");
      labels.put("explodedPie", "Explode Pie");
      labels.put("pieRatio", "Pie Ratio");
      labels.put("showReferenceLine", "Show Reference Line");
      labels.put("keepElementInPlot", "Keep Element in Plot");
      labels.put("polygonColor", "Always Show Color in Map");
      labels.put("oneLine", "As One Line");
      labels.put("includeParentLabels", "Include Parent Labels");
      labels.put("applyAestheticsToSource", "Apply Aesthetics to Source Nodes");
      labels.put("fillGapWithDash", "Fill Missing Data with Dash Line");
      labels.put("wordCloudFontScale", "Font Scale");
      labels.put("barCornerRadius", "Bar Corner Radius");
      labels.put("barRoundAllCorners", "Round All Corners");
      labels.put("contourLevels", "Levels (Density Contour)");
      labels.put("contourBandwidth", "Bandwidth (Density Contour)");
      labels.put("contourEdgeAlpha", "Edge Alpha (Density Contour)");
      labels.put("contourCellSize", "Cell Size (Density Contour)");
      labels.put("fillTimeGap", "Fill Time-Series Gaps With (Null or Zero)");
      labels.put("fillZero", "Fill Time-Series Gaps With (checked: Zero, unchecked: Null)");
      labels.put("webMap", "Use Web Map as Background");
      labels.put("backgroundColor", "Background (plot)");
      labels.put("mapEmptyColor", "Map Default Color");
      labels.put("borderColor", "Border Color");
      labels.put("paretoLineColor", "Pareto Line Color");
      labels.put("bandingXColor", "Banding X Color");
      labels.put("bandingXSize", "Banding X Size");
      labels.put("bandingYColor", "Banding Y Color");
      labels.put("bandingYSize", "Banding Y Size");
      labels.put("glossyEffect", "Glossy Effect");
      labels.put("sparkline", "Sparkline");
      labels.put("enableAdhocEditing", "Enable Ad Hoc Editing");
      labels.put("trendLineVisible", "Trend Line");
      labels.put("trendLineType", "Trend Line (type)");
      labels.put("trendLineStyle", "Trend Line Style");
      labels.put("trendLineMeasures", "For Measures");
      labels.put("projectForward", "Project Forward");
      labels.put("trendPerColor", "One Per Color");
      return Collections.unmodifiableMap(labels);
   }

   /**
    * Static captions keyed by property path, for an alias whose name is shared by controls with
    * different captions, so {@link #LABELS} (keyed by alias name alone) would mislabel one of
    * them (bug #81681): {@code alpha} is the Data Tip View popup's alpha on a table, crosstab
    * and calc table but the element opacity on a chart, text or image; {@code label} on a slider
    * is Advanced > Show Labels > Label, not the Label tab's {@code showLabel}; {@code tipOption} on
    * a text is the tooltip-only tip pane's Tooltip checkbox, not a Data Tip View choice.
    */
   private static final Map<String, String> PATH_LABELS = Map.ofEntries(
      Map.entry("tableAdvancedPaneModel.tipPaneModel.alpha", "Alpha (of the Data Tip View popup)"),
      Map.entry("crosstabAdvancedPaneModel.tipPaneModel.alpha", "Alpha (of the Data Tip View popup)"),
      Map.entry("calcTableAdvancedPaneModel.tipPaneModel.alpha", "Alpha (of the Data Tip View popup)"),
      Map.entry("sliderAdvancedPaneModel.sliderLabelPaneModel.label", "Label (Advanced > Show Labels > Label: label the tick marks; not the Label tab's showLabel)"),
      Map.entry("inputLabelPaneModel.showLabel", "Show Label (Label tab: show the label beside the input; not Advanced > Show Labels > Label)"),
      Map.entry("calendarAdvancedPaneModel.min", "Min (earliest selectable date)"),
      Map.entry("calendarAdvancedPaneModel.max", "Max (latest selectable date)"),
      Map.entry("textGeneralPaneModel.tipPaneModel.tipOption", "Tooltip (checked: show a tooltip; the text's tip pane is tooltip-only, no Data Tip View)"),
      Map.entry("dataInputPaneModel.table", "Target"),
      Map.entry("sliderGeneralPaneModel.numericRangePaneModel.minimum", "Minimum"),
      Map.entry("sliderGeneralPaneModel.numericRangePaneModel.maximum", "Maximum"),
      Map.entry("spinnerGeneralPaneModel.numericRangePaneModel.minimum", "Minimum"),
      Map.entry("spinnerGeneralPaneModel.numericRangePaneModel.maximum", "Maximum"));

   /**
    * Where a property's caption is itself model state rather than a fixed string, keyed by the
    * property's path. The caption varies with the model (bug #79727: the plot-options pane
    * captions the same {@code showPoints} checkbox "Show Lines" on a point chart and "Show
    * Points" on a line or radar chart), so {@link #LABELS}, keyed by alias name alone, cannot
    * carry it.
    */
   private static final Map<String, ModelCaption> MODEL_CAPTIONS = Map.of(
      "chartAdvancedPaneModel.chartPlotOptionsPaneModel.showPoints",
      new ModelCaption("chartAdvancedPaneModel.chartPlotOptionsPaneModel.showPointsLabel",
                       "chartAdvancedPaneModel.chartPlotOptionsPaneModel.showPointsVisible"));

   /**
    * The model properties that hold a property's own caption: {@code captionPath} is the sibling
    * string the Composer UI renders, and {@code visiblePath} is the flag that says whether the
    * UI shows the control at all (the caption of a hidden control is meaningless).
    */
   public record ModelCaption(String captionPath, String visiblePath) {
   }

   private static final Map<String, TypeAliases> REGISTRY = registry();

   private PropertyAliases() {
   }

   public static TypeAliases forType(String assemblyType) {
      TypeAliases entry = REGISTRY.get(normalize(assemblyType));

      if(entry == null) {
         throw new IllegalArgumentException(
            "No property vocabulary for assembly type '" + assemblyType + "' yet. Types " +
            "covered: " + String.join(", ", new TreeSet<>(REGISTRY.keySet())) + ". Raw dotted " +
            "paths are not available for uncovered types either, because the dialog model is " +
            "not known.");
      }

      return entry;
   }

   public static boolean covers(String assemblyType) {
      return REGISTRY.containsKey(normalize(assemblyType));
   }

   public static Set<String> coveredTypes() {
      return Collections.unmodifiableSet(REGISTRY.keySet());
   }

   /**
    * Whether {@code assemblyType}'s setter derives {@code dataInputPaneModel.variable} from
    * {@code dataInputPaneModel.table} rather than reading the field back -- see {@link
    * #VARIABLE_FLAG_DERIVED_TYPES}.
    */
   public static boolean derivesVariableFlagFromTable(String assemblyType) {
      return VARIABLE_FLAG_DERIVED_TYPES.contains(normalize(assemblyType));
   }

   /** Whether {@code assemblyType} is one of the three types {@link #listInput} registers. */
   public static boolean isListInputType(String assemblyType) {
      return LIST_INPUT_TYPES.contains(normalize(assemblyType));
   }

   /** Whether {@code assemblyType} is one of the three types {@link #dataOutput} registers. */
   public static boolean isDataOutputType(String assemblyType) {
      return DATA_OUTPUT_TYPES.contains(normalize(assemblyType));
   }

   /**
    * The Composer UI's own caption for {@code alias}, if this registry has one -- see
    * {@link #LABELS}. {@code null} when the alias's own name is the only name it has.
    */
   public static String labelFor(String alias) {
      return LABELS.get(alias);
   }

   /**
    * The caption of the property at {@code path} under {@code alias}: the path's own caption
    * ({@link #PATH_LABELS}) when it has one, else {@link #labelFor(String)}.
    */
   public static String labelFor(String alias, String path) {
      String byPath = path == null ? null : PATH_LABELS.get(path);
      return byPath != null ? byPath : LABELS.get(alias);
   }

   /**
    * The model-held caption for the property at {@code path}, if its caption is model state --
    * see {@link #MODEL_CAPTIONS}. {@code null} when the caption is static.
    */
   public static ModelCaption modelCaptionFor(String path) {
      return MODEL_CAPTIONS.get(path);
   }

   /**
    * Resolves a key for a <b>write</b>, on top of {@link #resolve}.
    *
    * <p>The viewsheet's own vocabulary has properties that are readable — they come back from
    * {@code list_viewsheet_properties} / {@code get_viewsheet_properties} — but refuse to be
    * <i>written</i> through a properties patch, because the write would be a hazard the
    * ordinary "set a scalar" contract does not cover: authoring script through a second,
    * ungoverned path, or replacing a structure that is relational to other assemblies in the
    * sheet rather than a simple {@code info.setX}. {@code vsScriptPane} is refused outright —
    * it is not even in the vocabulary, since it is never offered as something to set at all.
    *
    * <p>The refusal checks the <b>resolved path</b>, not just the input key, so the raw-dotted-
    * path escape hatch cannot reach the same field under a different spelling — e.g.
    * {@code vsScriptPane.onInit} is refused exactly like {@code vsScriptPane} is.
    */
   public static String resolveForWrite(String assemblyType, String key) {
      return resolveForWrite(assemblyType, key, null, null);
   }

   /**
    * {@link #resolveForWrite(String, String)} that first proves a raw dotted key exists on the
    * dialog model (bug 81050). The refusals below match on the key's suffix/leaf, so without
    * this a typo'd pane prefix ({@code bogusPaneModel.sizePositionPaneModel.cellHeight}) was
    * refused as a real read-only field instead of reported as an unknown property. Aliases are
    * not checked (the registry test already proves them).
    *
    * @param modelClass the dialog model's class, or null to skip the existence check.
    * @param model      the live model instance, or null; when given the walk follows runtime
    *                   classes (what {@link PropertyPath#get}/{@code set} follow) rather than
    *                   declared getter types, which can be a supertype of the runtime class.
    */
   public static String resolveForWrite(String assemblyType, String key, Class<?> modelClass,
                                        Object model)
   {
      String normalizedType = normalize(assemblyType);

      if(modelClass != null && key != null && key.contains(".") &&
         !forType(assemblyType).aliases().containsKey(key))
      {
         // The hierarchy refusal is prefix-anchored, so it cannot misfire on a typo'd pane
         // prefix (81050), and it must win over "does not exist" for indexed spellings such as
         // dimensions0.members (81919), which the walk cannot resolve but the tools replace.
         String hierarchyRefusal = hierarchyDimensionsWriteRefusal(normalizedType, key);

         if(hierarchyRefusal != null) {
            throw new IllegalArgumentException(hierarchyRefusal);
         }

         PropertyPath.requireExists(modelClass, model, resolve(assemblyType, key));
      }

      String refusal = writeRefusal(normalizedType, key);

      if(refusal != null) {
         throw new IllegalArgumentException(refusal);
      }

      String path = resolve(assemblyType, key);
      refusal = writeRefusal(normalizedType, path);

      if(refusal != null) {
         throw new IllegalArgumentException(refusal);
      }

      return path;
   }

   /**
    * Resolves a whole patch for a write: each key through {@link #resolveForWrite}, then refuses
    * a patch in which two keys resolve to the same path -- an alias beside the raw spelling of
    * the same property, say -- since applying both would silently keep whichever came last.
    * Paths are compared exactly, so two properties that differ only in later-letter case stay
    * distinct. Refused regardless of the values, so nothing is written for an ambiguous patch.
    *
    * @return input key to resolved path, in patch order.
    */
   public static Map<String, String> resolvePatchForWrite(String assemblyType,
                                                          Collection<String> keys)
   {
      return resolvePatchForWrite(assemblyType, keys, null, null);
   }

   /** {@link #resolvePatchForWrite(String, Collection)} with the model existence check. */
   public static Map<String, String> resolvePatchForWrite(String assemblyType,
                                                          Collection<String> keys,
                                                          Class<?> modelClass, Object model)
   {
      Map<String, String> resolved = new LinkedHashMap<>();
      Map<String, String> keyByPath = new HashMap<>();

      for(String key : keys) {
         String path = resolveForWrite(assemblyType, key, modelClass, model);
         String first = keyByPath.putIfAbsent(path, key);

         if(first != null) {
            throw new IllegalArgumentException(
               "'" + first + "' and '" + key + "' both set '" + path + "'. Send each " +
               "property once. Nothing was changed.");
         }

         resolved.put(key, path);
      }

      return resolved;
   }

   /**
    * Every write refusal, checked against both the input key and the resolved path so the
    * raw-dotted-path escape hatch cannot reach a refused field under a different spelling.
    */
   private static String writeRefusal(String normalizedType, String pathOrKey) {
      String refusal = viewsheetWriteRefusal(normalizedType, pathOrKey);

      if(refusal != null) {
         return refusal;
      }

      refusal = hierarchyDimensionsWriteRefusal(normalizedType, pathOrKey);

      if(refusal != null) {
         return refusal;
      }

      refusal = chartWriteRefusal(normalizedType, pathOrKey);

      return refusal != null ? refusal : deadFieldWriteRefusal(normalizedType, pathOrKey);
   }

   /**
    * Refuses a write to one of the {@link #DEAD_FIELDS}/{@link #REFRESH_DEAD_TYPES} entries --
    * fields with a getter/setter pair that this assembly type's apply method never reads back.
    */
   private static boolean registersSizePosition(String normalizedType) {
      TypeAliases aliases = REGISTRY.get(normalizedType);
      return aliases != null &&
         aliases.aliases().values().stream().anyMatch(p -> isSizePositionPath(p, "top"));
   }

   /**
    * Whether {@code path} addresses {@code field} of a {@code SizePositionPaneModel}, whether the
    * pane sits under a prefix ({@code xGeneralPaneModel.sizePositionPaneModel.top}) or is a root
    * field of the dialog model (embedded viewsheet: {@code sizePositionPaneModel.top}).
    */
   static boolean isSizePositionPath(String path, String field) {
      String pane = "sizePositionPaneModel." + field;
      return path.equals(pane) || path.endsWith("." + pane);
   }

   private static String deadFieldWriteRefusal(String normalizedType, String pathOrKey) {
      if(pathOrKey == null) {
         return null;
      }

      String leaf = pathOrKey.substring(pathOrKey.lastIndexOf('.') + 1);
      Set<String> dead = DEAD_FIELDS.get(normalizedType);
      String deadEntry = dead == null ? null : dead.stream()
         .filter(entry -> pathOrKey.equals(entry) || pathOrKey.endsWith("." + entry))
         .findFirst().orElse(null);

      if(deadEntry != null) {
         if("viewsheet".equals(normalizedType) && ("width".equals(leaf) || "height".equals(leaf))) {
            // The setter does apply a size, so the generic "never reads it back" text is false.
            return "'" + leaf + "' is read-only on an embedded viewsheet. Its size is derived " +
               "from the embedded dashboard's own contents every time the sheet is laid out, so " +
               "a write would be accepted and then discarded. Resize the components inside the " +
               "child dashboard instead, or move this one with left/top (or edit op:move).";
         }

         String named = deadEntry.contains(".") ? pathOrKey : leaf;
         String hint = DEAD_FIELD_HINTS.get(deadEntry);

         return "'" + named + "' is read-only on " + normalizedType + ". It has a getter/setter " +
            "pair on the dialog model, populated on every read, but this type's apply method " +
            "never reads it back -- a write would report success and change nothing." +
            (hint == null ? "" : " " + hint) +
            ("groupcontainer".equals(normalizedType) &&
             ("width".equals(deadEntry) || "height".equals(deadEntry))
               ? " A group's size is always the bounding box of its members: resize the " +
                 "members instead (the group re-fits to them), or set left/top to move the group."
               : "");
      }

      String sizeField = SIZE_POSITION_LIVE_TYPES.keySet().stream()
         .filter(f -> isSizePositionPath(pathOrKey, f))
         .findFirst().orElse(null);

      if(sizeField != null && registersSizePosition(normalizedType) &&
         !SIZE_POSITION_LIVE_TYPES.get(sizeField).contains(normalizedType))
      {
         return "'" + pathOrKey + "' is read-only on " + normalizedType + ". It has a getter/" +
            "setter pair on the dialog model, populated on every read, but this type's apply " +
            "method never reads it back -- a write would report success and change nothing.";
      }

      if("refresh".equals(leaf) && REFRESH_DEAD_TYPES.contains(normalizedType)) {
         return "'refresh' is read-only on " + normalizedType + ". It is real for the input " +
            "assemblies and submit, but this type's own apply method never reads " +
            "basicGeneralPaneModel.refresh back -- a write would report success and change " +
            "nothing.";
      }

      // locked is aliased through the shared sizePosition helper for every assembly type, but
      // SizePositionPaneModel.isLocked() has zero real consumers anywhere in
      // core/src/main/java -- no *PropertyDialogService apply method ever reads it back, for
      // any type, including image/line/oval/rectangle (bug #76894: an earlier version of this
      // file carved those four out as exceptions, but their apply methods never read
      // isLocked() either -- confirmed by exhaustive grep). sheet is the only real exception.
      // Image and Shape (line/oval/rectangle) do have a genuine, separate lock mechanism -- it
      // just lives entirely on LockableVSAssembly (mutated by
      // ComposerObjectService.changeLockState), reached through edit(op:"set_lock"), not
      // through this dialog-model field.
      if("locked".equals(leaf) && !SHEET.equals(normalizedType)) {
         return "'locked' is read-only on " + normalizedType + " through " +
            "set_assembly_properties. It has a getter/setter pair on the dialog model, " +
            "populated on every read, but this type's apply method never reads it back -- a " +
            "write would report success and change nothing. Use edit(op:\"set_lock\") to " +
            "lock/unlock this assembly instead.";
      }

      // BasicGeneralPaneModel.enabled is the Editable flag wearing the wrong name: no assembly
      // type's apply method reads it back (the live switch is generalPropPaneModel.enabled).
      if("enabled".equals(leaf) && pathOrKey.contains("basicGeneralPaneModel")) {
         TypeAliases aliases = REGISTRY.get(normalizedType);
         boolean hasAlias = aliases != null && aliases.aliases().containsKey("enabled") &&
            !DEAD_FIELDS.getOrDefault(normalizedType, Set.of()).contains("enabled");

         return "'basicGeneralPaneModel.enabled' is read-only on " + normalizedType + ". It has " +
            "a getter/setter pair on the dialog model, populated on every read, but this type's " +
            "apply method never reads it back -- a write would report success and change " +
            "nothing. " + (hasAlias
               ? "Use the 'enabled' alias instead, which resolves to the live " +
                 "generalPropPaneModel.enabled."
               : "This type has no live enabled switch.");
      }

      return null;
   }

   /** The one hierarchy field with no scalar write path; see {@link #hierarchyDimensionsWriteRefusal}. */
   private static final String HIERARCHY_DIMENSIONS_FIELD = "hierarchyPropertyPaneModel.dimensions";

   /**
    * Refuses a write to {@code hierarchyPropertyPaneModel.dimensions} on chart or crosstab -- a
    * {@code VSDimensionModel[]} that {@link PropertyPath#coerce} cannot build (bug #76771,
    * mirroring {@code chartTargetLinesPaneModel} on bug #76770). Checked for both assembly types
    * since the field, and the failure, are identical on both -- {@code hierarchyPropertyPaneModel}
    * is not registered here at all, so both fall through to the same raw-dotted-path escape hatch
    * and the same {@code coerce} gap. See {@link HierarchyDimensionService}'s class doc for why a
    * hand-built bean is dangerous here specifically (a column can silently double as a measure, or
    * the write can throw, depending on whether the column happens to be found).
    *
    * <p>Sibling fields on the same pane -- {@code columnList}, {@code grayedOutFields}, {@code cube}
    * -- are deliberately NOT refused here: nothing writes them today, so they are out of this
    * bug's scope, and refusing a field with no replacement tool would just be a worse error
    * message than the generic coercion failure they already get.
    */
   private static String hierarchyDimensionsWriteRefusal(String normalizedType, String pathOrKey) {
      if(pathOrKey == null ||
         !("chart".equals(normalizedType) || "crosstab".equals(normalizedType)) ||
         !isOrUnder(pathOrKey, HIERARCHY_DIMENSIONS_FIELD))
      {
         return null;
      }

      return "'" + HIERARCHY_DIMENSIONS_FIELD + "' is not settable through " +
         "set_assembly_properties. Its entries are VSDimensionModel objects, not scalars -- " +
         "PropertyPath builds arrays of primitives, String and enums and nothing else -- and " +
         "hand-writing one is how a column ends up silently double-booked as a measure, or the " +
         "write throws outright, depending on whether the column happens to be found in the " +
         "pane's own column list. Use add_hierarchy_dimension / update_hierarchy_dimension / " +
         "remove_hierarchy_dimension, " +
         "which build the dimension from the pane's own column catalog. Reading is fine -- call " +
         "get_assembly_properties with raw=true, or list_hierarchy_dimensions.";
   }

   /**
    * Refuses a write to one of the chart line pane's derived capability flags.
    *
    * <p>This is the first assembly-type refusal to exist; the mechanism was already routed for it.
    * The message names the flag and says what to change instead, because "it did not work" with no
    * reason is what sent someone reading {@code ChartLinePaneModel} to find out that these fields
    * are recomputed on every read.
    */
   private static String chartWriteRefusal(String normalizedType, String pathOrKey) {
      if(!"chart".equals(normalizedType) || pathOrKey == null) {
         return null;
      }

      // Checked before the leaf lookup below, which returns early for anything that is not one
      // of the capability flags. `contains` rather than isOrUnder because the pane is reachable
      // by its own name as well as under chartAdvancedPaneModel, and both spellings deserve the
      // same answer.
      if(pathOrKey.contains(TARGET_LINES_PANE)) {
         return "'" + TARGET_LINES_PANE + "' is not settable through set_assembly_properties. " +
            "Its chartTargets are TargetInfo objects, not scalars -- PropertyPath builds arrays " +
            "of primitives, String and enums and nothing else -- and hand-writing one is how " +
            "you get a target that saves, lists back, and never draws: a tabFlag outside 0/1/2 " +
            "is a total no-op, a null measure or colour NPEs inside the commit, a non-numeric " +
            "value produces a line with no boundaries, and an index the descriptor does not " +
            "have is silently dropped. Use add_chart_target_line (fixed value) / add_chart_target " +
            "(formula, band, statistics) / edit_chart_target (change an existing " +
            "one in place) / remove_chart_target_line, " +
            "which build the target from the model's own newTargetInfo template. Reading is " +
            "fine -- call get_assembly_properties with raw=true, or list_chart_target_lines.";
      }

      String leaf = pathOrKey.substring(pathOrKey.lastIndexOf('.') + 1);

      if(!CHART_READ_ONLY_FLAGS.contains(leaf)) {
         return null;
      }

      return "'" + leaf + "' is read-only. It reports whether this chart TYPE offers that " +
         "control -- the dialog uses it to decide what to show -- and is recomputed from the " +
         "chart type on every read, so a write to it cannot survive. Setting it would have " +
         "reported success and changed nothing. To change whether grid or trend lines apply, " +
         "set the properties themselves (gridLine/trendLine colours and styles, facetGrid) or " +
         "change the chart type with set_chart_type.";
   }

   /**
    * Resolves an agent-supplied key to a model path: exact alias first, then the key as a raw
    * dotted path. A key that is neither throws with near-matches — it is never dropped.
    */
   public static String resolve(String assemblyType, String key) {
      TypeAliases entry = forType(assemblyType);
      String alias = entry.aliases().get(key);

      if(alias != null) {
         return alias;
      }

      if(key != null && key.contains(".")) {
         // A dotted key is the documented raw escape hatch. PropertyPath validates it and
         // fails loud if it does not resolve, so nothing silently no-ops here. It is returned
         // in its canonical spelling so every exact-spelling guard downstream (and the second
         // writeRefusal check in resolveForWrite) sees one form of it (bug #78393).
         return lowerSegmentInitials(key);
      }

      // A selection's source is refused on every raw path too (SelectionSourceGuard), so
      // advertising the raw escape hatch for it would only lead to a second refusal (#78480).
      if(SELECTION_SOURCE_TYPES.contains(entry.assemblyType()) && key != null &&
         SELECTION_SOURCE_WORDS.contains(key.toLowerCase(Locale.ROOT)))
      {
         throw new IllegalArgumentException(
            "'" + key + "' is not a property of " + entry.assemblyType() + ": a " +
            entry.assemblyType() + "'s data source (table, additional tables, bound " +
            "column(s)) is set with set_selection_source, not set_assembly_properties.");
      }

      // View state that lives outside the property dialog model is not reachable by a raw path
      // either, so the hint names the tool that does carry it (Redmine #80451).
      if(key != null && SELECTION_LAYOUT_WORDS.getOrDefault(entry.assemblyType(), Map.of())
         .containsKey(key.toLowerCase(Locale.ROOT)))
      {
         throw new IllegalArgumentException(
            "'" + key + "' is not a property of " + entry.assemblyType() + ": " +
            SELECTION_LAYOUT_WORDS.get(entry.assemblyType()).get(key.toLowerCase(Locale.ROOT)) +
            ", set with set_selection_layout, not set_assembly_properties.");
      }

      throw new IllegalArgumentException(
         "'" + key + "' is not a property of " + entry.assemblyType() + "." +
         nearest(key, entry.aliases().keySet()) +
         " Known names: " + String.join(", ", new TreeSet<>(entry.aliases().keySet())) +
         ". A raw model path (containing a '.') is also accepted.");
   }

   /** Assembly type -> lower-cased layout view-state name -> what it is (#80451). */
   private static final Map<String, Map<String, String>> SELECTION_LAYOUT_WORDS = Map.of(
      "selectiontree", Map.of("expandall", "it is the tree's expand-all view state"),
      "selectioncontainer", Map.of(
         "titleratio", "it is the Selection Container's title / selected-text width ratio"));

   private static final Set<String> SELECTION_SOURCE_TYPES =
      Set.of("selectionlist", "selectiontree", "timeslider", "calendar");

   /** Lower-cased short names an agent tries for a selection's source. */
   private static final Set<String> SELECTION_SOURCE_WORDS = Set.of(
      "table", "tables", "selectedtable", "additionaltables", "additionaltable", "column",
      "columns", "selectedcolumn", "selectedcolumns", "composite", "parentid", "parentidcolumn",
      "idcolumn", "labelcolumn", "parentidref", "idref", "labelref", "source", "datasource");

   /**
    * PropertyPath resolves each segment through {@code get/set + capitalize(segment)}, so the
    * first letter of every segment is case-insensitive there. Lowering it gives every keyed
    * guard one canonical spelling of a raw path (bugs #77027 item 3, #78393); only the first
    * character is touched, as the remaining characters are matched exactly by PropertyPath.
    */
   public static String lowerSegmentInitials(String key) {
      if(key == null || key.indexOf('.') < 0) {
         return key;
      }

      String[] segments = PropertyPath.segments(key);

      for(int i = 0; i < segments.length; i++) {
         String segment = segments[i];
         segments[i] = PropertyPath.canonicalInitial(segment.charAt(0)) + segment.substring(1);
      }

      return String.join(".", segments);
   }

   /** The only two paths under the Filters / Localization tabs that a write may name. */
   public static final String FILTERS_SHARED_PATH = "filtersPane.sharedFilters";
   public static final String LOCALIZED_PATH = "localizationPane.localized";

   /**
    * The viewsheet-level write refusals. Checked against both the input key (so
    * {@code vsScriptPane}, which is not in the vocabulary at all, still gets a specific,
    * explanatory refusal rather than a generic "unknown key") and the resolved path (so the
    * same field cannot be reached by a different spelling — a raw dotted path, or a registered
    * alias that happens to map onto it).
    */
   private static String viewsheetWriteRefusal(String normalizedType, String pathOrKey) {
      if(!SHEET.equals(normalizedType) || pathOrKey == null) {
         return null;
      }

      if(isOrUnder(pathOrKey, "vsScriptPane")) {
         return "'vsScriptPane' is not settable through set_viewsheet_properties. It carries " +
            "the viewsheet's onInit/onLoad script; writing it through a properties patch would " +
            "be a second, ungoverned path to authoring viewsheet script. Use update_script " +
            "instead. Reading it is fine — call get_viewsheet_properties with raw=true.";
      }

      if(isOrUnder(pathOrKey, "filtersPane") && !FILTERS_SHARED_PATH.equals(pathOrKey)) {
         return "'filtersPane' is only settable through set_viewsheet_properties as one list (" +
            "'" + pathOrKey + "' is not). The Filters tab is written as: set '" + FILTERS_SHARED_PATH + "' to the " +
            "complete array of {column, filterId} assignments (column is the selection/input " +
            "assembly's name; filterId defaults to that name). 'filtersPane.filters' is only " +
            "the list of assemblies that are not shared, so writing it would un-share them.";
      }

      if(isOrUnder(pathOrKey, "localizationPane") && !LOCALIZED_PATH.equals(pathOrKey)) {
         return "'localizationPane' is only settable through set_viewsheet_properties as one " +
            "list ('" + pathOrKey + "' is not). The Localization tab is written as: set '" + LOCALIZED_PATH + "' to the " +
            "complete array of {name, textId} entries (name is a component key from " +
            "get_viewsheet_properties raw=true, localizationPane.components, such as " +
            "B5Chart^_^Title). 'localizationPane.components' is the read-only component tree.";
      }

      // Lowercased as a whole: PropertyPath accepts a capitalized first letter on any segment
      // (getX + capitalize), so a case-sensitive prefix here would be bypassed by
      // "SelectDataSourceDialogModel.DataSource.path" and still reach the live entry.
      if(isOrUnder(pathOrKey.toLowerCase(Locale.ROOT), DATA_SOURCE_DIALOG.toLowerCase(Locale.ROOT))) {
         return "'" + DATA_SOURCE_DIALOG + "' is not settable through " +
            "set_viewsheet_properties. Its dataSource is the viewsheet's live base AssetEntry, " +
            "shared by reference with the dialog model: a leaf write edits that entry in place " +
            "(path no longer matching its identifier) without ever rebinding the viewsheet, and " +
            "the stale entry is then saved with the sheet. Use set_viewsheet_data_source to " +
            "rebind or clear the base (it resolves a real, permission-checked entry), or " +
            "attach_base_worksheet for a viewsheet with no base yet. Reading it is fine -- call " +
            "get_viewsheet_properties with raw=true.";
      }

      // Canonicalised first: PropertyPath accepts a capitalised initial on any segment, so a
      // leaf spelled "screensPane.ScaleToScreen" must be recognised as the allowed scalar.
      String canonical = lowerSegmentInitials(pathOrKey);

      if(isOrUnder(canonical, "screensPane")) {
         if(SCREEN_SIZING_PATHS.contains(canonical)) {
            return null;
         }

         return "'screensPane' is not settable through set_viewsheet_properties, except its " +
            "screen-sizing scalars (targetScreen, templateWidth, templateHeight, scaleToScreen, " +
            "fitToWidth, balancePadding). Device layouts are managed with manage_device_layout " +
            "and the print layout with set_print_layout.";
      }

      return null;
   }

   /**
    * The Layout tab's Target Screen / Scale to Screen block: the only {@code screensPane} fields
    * that are plain main-layout scalars. The rest (device layouts, print layout, the device
    * catalogue) stay refused.
    */
   private static final Set<String> SCREEN_SIZING_PATHS = Set.of(
      "screensPane.targetScreen", "screensPane.templateWidth", "screensPane.templateHeight",
      "screensPane.scaleToScreen", "screensPane.fitToWidth", "screensPane.balancePadding");

   /** The Options dialog's Data Source sub-model; see {@link #viewsheetWriteRefusal}. */
   private static final String DATA_SOURCE_DIALOG = "vsOptionsPane.selectDataSourceDialogModel";

   /**
    * {@code path} is {@code prefix} or a path under it. Besides {@code .}, an index spelling right
    * after the prefix -- {@code [} or a run of digits ({@code dimensions[0]}, {@code dimensions0})
    * -- counts as under it, so a misspelled path still gets the specific refusal and not
    * PropertyPath's generic "not a property" (it has no index syntax, so none of these ever
    * wrote). A future prefix must not have a real sibling field named prefix + digits.
    */
   private static boolean isOrUnder(String path, String prefix) {
      if(!path.startsWith(prefix)) {
         return false;
      }

      int i = prefix.length();

      while(i < path.length() && Character.isDigit(path.charAt(i))) {
         i++;
      }

      return i == path.length() || path.charAt(i) == '.' || path.charAt(i) == '[';
   }

   private static String nearest(String key, Set<String> candidates) {
      String best = null;
      int bestDistance = Integer.MAX_VALUE;

      for(String candidate : candidates) {
         int distance = distance(key == null ? "" : key.toLowerCase(), candidate.toLowerCase());

         if(distance < bestDistance) {
            bestDistance = distance;
            best = candidate;
         }
      }

      return best != null && bestDistance <= 3 ? " Did you mean '" + best + "'?" : "";
   }

   private static int distance(String a, String b) {
      int[] previous = new int[b.length() + 1];
      int[] current = new int[b.length() + 1];

      for(int j = 0; j <= b.length(); j++) {
         previous[j] = j;
      }

      for(int i = 1; i <= a.length(); i++) {
         current[0] = i;

         for(int j = 1; j <= b.length(); j++) {
            int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
            current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1),
                                  previous[j - 1] + cost);
         }

         int[] swap = previous;
         previous = current;
         current = swap;
      }

      return previous[b.length()];
   }

   // Assembly classes whose name does not strip to their registry key. The Composer calls
   // CurrentSelectionVSAssembly a "Selection Container", and the registry and bindings key it that
   // way; stripping VSAssembly would yield "currentselection", which nothing registers.
   // EmbeddedTableVSAssembly extends TableVSAssembly and is edited through the same Table
   // property dialog, so it shares the Table vocabulary and bindings; stripping VSAssembly would
   // yield "embeddedtable", which PropertyAliases does not cover.
   private static final Map<String, String> TYPE_OVERRIDES =
      Map.of("CurrentSelectionVSAssembly", "SelectionContainer",
             "EmbeddedTableVSAssembly", "Table");

   /**
    * The registry key of a viewsheet assembly's concrete type ({@code "text"}, {@code "chart"},
    * {@code "selectiontree"}, ...), or {@code null} for no assembly. Derived from the class name,
    * so it does not say whether the registry covers the type -- see {@link #covers}.
    */
   public static String typeKeyOf(Object vsAssembly) {
      String type = typeNameOf(vsAssembly);

      return type == null ? null : type.toLowerCase();
   }

   /** {@link #typeKeyOf} before lower-casing: the name the Composer shows in messages. */
   static String typeNameOf(Object vsAssembly) {
      if(vsAssembly == null) {
         return null;
      }

      String simple = vsAssembly.getClass().getSimpleName();

      return TYPE_OVERRIDES.containsKey(simple) ? TYPE_OVERRIDES.get(simple)
         : simple.endsWith("VSAssembly")
         ? simple.substring(0, simple.length() - "VSAssembly".length()) : simple;
   }

   /**
    * The alias {@code assemblyType} has for the raw model path {@code rawPath}, or {@code null}
    * when it has none (or does not cover the type). The reverse of {@link #resolve}: a raw path
    * several types share can be an alias on one and not on another ({@code
    * dataInputPaneModel.columnValue} is {@code columnValue} on a slider, {@code writeBackColumn}
    * on a combo box). If more than one alias names the path, the shortest wins, then the
    * alphabetically first, so the answer is stable.
    */
   public static String aliasFor(String assemblyType, String rawPath) {
      if(rawPath == null || !covers(assemblyType)) {
         return null;
      }

      String canonical;

      try {
         canonical = lowerSegmentInitials(rawPath);
      }
      catch(IllegalArgumentException ex) {
         return null;
      }

      String best = null;

      for(Map.Entry<String, String> e : forType(assemblyType).aliases().entrySet()) {
         if(!canonical.equals(lowerSegmentInitials(e.getValue()))) {
            continue;
         }

         String alias = e.getKey();

         if(best == null || alias.length() < best.length() ||
            (alias.length() == best.length() && alias.compareTo(best) < 0))
         {
            best = alias;
         }
      }

      return best;
   }

   private static String normalize(String assemblyType) {
      return assemblyType == null ? "" : assemblyType.trim().toLowerCase();
   }

   // ── the registry ──────────────────────────────────────────────────────────

   private static Map<String, TypeAliases> registry() {
      Map<String, TypeAliases> registry = new LinkedHashMap<>();
      register(registry, "gauge", GaugePropertyDialogModel.class, gauge());
      register(registry, "text", TextPropertyDialogModel.class, text());
      // Immutables models. These were "not covered" until PropertyPath learned to read a bare
      // Immutables accessor and to rebuild immutable levels through withX — the paths below run
      // through two immutable levels into a mutable OutputGeneralPaneModel.
      register(registry, "image", ImagePropertyDialogModel.class, image());

      register(registry, "chart", ChartPropertyDialogModel.class, chart());
      register(registry, "table", TableViewPropertyDialogModel.class, table());
      register(registry, "crosstab", CrosstabPropertyDialogModel.class, crosstab());
      register(registry, "selectionlist", SelectionListPropertyDialogModel.class,
               selectionList());
      register(registry, "selectiontree", SelectionTreePropertyDialogModel.class,
               selectionTree());

      // Phase 3 batch a — the input assemblies, all on VSInputService, plus range slider,
      // calendar and tab.
      register(registry, "checkbox", CheckboxPropertyDialogModel.class,
               listInput("checkboxGeneralPaneModel", true, false, true));
      register(registry, "combobox", ComboboxPropertyDialogModel.class,
               comboBoxOnly(listInput("comboboxGeneralPaneModel", false, true, false),
                            "comboboxGeneralPaneModel"));
      register(registry, "radiobutton", RadioButtonPropertyDialogModel.class,
               listInput("radioButtonGeneralPaneModel", true, false, false));
      register(registry, "slider", SliderPropertyDialogModel.class, slider());
      register(registry, "spinner", SpinnerPropertyDialogModel.class, spinner());
      register(registry, "textinput", TextInputPropertyDialogModel.class, textInput());
      register(registry, "timeslider", RangeSliderPropertyDialogModel.class, rangeSlider());
      register(registry, "calendar", CalendarPropertyDialogModel.class, calendar());
      register(registry, "tab", TabPropertyDialogModel.class, tab());

      // Phase 3 batch b — containers, shapes, submit, calc table.
      register(registry, "calctable", CalcTablePropertyDialogModel.class, calcTable());
      register(registry, "groupcontainer", GroupContainerPropertyDialogModel.class,
               groupContainer());
      register(registry, "line", LinePropertyDialogModel.class, line());
      register(registry, "oval", OvalPropertyDialogModel.class, oval());
      register(registry, "rectangle", RectanglePropertyDialogModel.class, rectangle());
      register(registry, "selectioncontainer", SelectionContainerPropertyDialogModel.class,
               selectionContainer());
      register(registry, "submit", SubmitPropertyDialogModel.class, submit());

      // The viewsheet's own properties -- the assembly-less target.
      //
      // Keyed "sheet", not "viewsheet", because "viewsheet" is the ASSEMBLY type name:
      // Viewsheet implements VSAssembly, so AssemblyPropertyService.typeOf derives "viewsheet"
      // from the class of an embedded-viewsheet assembly. Registering the sheet's own vocabulary
      // under that name would have made an embedded viewsheet resolve to the sheet's properties.
      register(registry, SHEET, ViewsheetPropertyDialogModel.class, viewsheet());

      // An embedded viewsheet ASSEMBLY (bug #80150), registered together with its binding in
      // AssemblyPropertyService: registering it without one would give "No property service
      // wired for assembly type 'viewsheet'". Distinct from SHEET above, the sheet's own
      // vocabulary.
      register(registry, "viewsheet", ViewsheetObjectPropertyDialogModel.class,
               embeddedViewsheet());
      return Collections.unmodifiableMap(registry);
   }

   private static void register(Map<String, TypeAliases> registry, String type,
                                Class<?> modelClass, Map<String, String> aliases)
   {
      registry.put(type, new TypeAliases(type, modelClass, Collections.unmodifiableMap(aliases)));
   }

   /**
    * The general pane an <i>output</i> assembly shares — gauge, text and friends nest it one
    * level deeper, under {@code outputGeneralPaneModel}.
    */
   private static void outputGeneral(Map<String, String> aliases, String prefix) {
      basicGeneral(aliases, prefix + ".outputGeneralPaneModel.generalPropPaneModel");
      // Only gauge/text/image (the outputGeneral() family) ever apply shadow back to the real
      // assembly -- see VSFloatable.isShadow(), consulted only for OutputVSAssemblyInfo/
      // ShapeVSAssemblyInfo. The dataGeneral() family (chart, table, submit, ...) inherits an
      // unused field from the class hierarchy that no dialog service or renderer ever reads.
      aliases.put("shadow",
         prefix + ".outputGeneralPaneModel.generalPropPaneModel.basicGeneralPaneModel.shadow");
   }

   /**
    * The general pane a <i>data</i> assembly shares — chart, table, crosstab and the selection
    * assemblies hold {@code generalPropPaneModel} directly. The two shapes differ by exactly
    * one level, which is the kind of near-miss the invariant test exists to catch.
    */
   private static void dataGeneral(Map<String, String> aliases, String prefix) {
      basicGeneral(aliases, prefix + ".generalPropPaneModel");
   }

   /**
    * Shapes — line, oval, rectangle — hold {@code basicGeneralPaneModel} directly, with no
    * {@code generalPropPaneModel} between. A third shape, one level shallower than data
    * assemblies and two shallower than output ones.
    */
   private static void shapeGeneral(Map<String, String> aliases, String prefix) {
      String basic = prefix + ".basicGeneralPaneModel";
      aliases.put("name", basic + ".name");
      aliases.put("visible", basic + ".visible");
      aliases.put("primary", basic + ".primary");
   }

   private static void basicGeneral(Map<String, String> aliases, String generalPrefix) {
      String basic = generalPrefix + ".basicGeneralPaneModel";
      aliases.put("name", basic + ".name");
      aliases.put("visible", basic + ".visible");
      // Deliberately NOT basicGeneralPaneModel.enabled, one level down with its siblings.
      // That field is the Editable flag wearing the wrong name -- its own setter is declared
      // setEnabled(boolean editable) and toString() prints it as editable= -- and nothing in the
      // tree ever writes it, so an alias pointing there read a permanent default of false and
      // wrote somewhere no one reads. The live switch is GeneralPropPaneModel.enabled, which
      // every property dialog service fills from VSAssemblyInfo.getEnabledValue().
      aliases.put("enabled", generalPrefix + ".enabled");
      aliases.put("primary", basic + ".primary");
      aliases.put("refresh", basic + ".refresh");
   }

   /**
    * "Submit on Change" — declared per input type rather than folded into {@link #basicGeneral}.
    *
    * <p>The field itself lives on the shared {@code GeneralPropPaneModel} that every assembly
    * carries, so folding it into {@code basicGeneral} would have been one line. It is not done
    * that way on purpose: only the six input dialogs call
    * {@code generalPropPaneModel.setShowSubmitCheckbox(true)} (VSInputService), and on a chart,
    * table or gauge the field is inherited, never read and never applied — aliasing it there
    * would be the same "exposes but does nothing" trap {@code shadow} and
    * {@code sliderLabelPaneModel.showLabel} are kept out of the table for.
    *
    * <p>Without this the property was genuinely applied by {@code VSInputService} and genuinely
    * writable through its raw dotted path, but {@code list_assembly_properties} and
    * {@code get_assembly_properties} both iterate this alias map alone, so it was discoverable
    * only by reverse-engineering {@code get_assembly_properties(raw: true)} (VOF-008).
    */
   private static void submitOnChange(Map<String, String> aliases, String prefix) {
      aliases.put("submitOnChange", prefix + ".generalPropPaneModel.submitOnChange");
   }

   /** Title bar, on the assemblies that have one. */
   private static void title(Map<String, String> aliases, String prefix) {
      aliases.put("titleVisible", prefix + ".titlePropPaneModel.visible");
      aliases.put("title", prefix + ".titlePropPaneModel.title");
   }

   private static void sizePosition(Map<String, String> aliases, String prefix) {
      String size = prefix + ".sizePositionPaneModel";
      aliases.put("top", size + ".top");
      aliases.put("left", size + ".left");
      aliases.put("width", size + ".width");
      aliases.put("height", size + ".height");
      aliases.put("locked", size + ".locked");
   }

   /**
    * {@code titleHeight} on the title-bearing selection assemblies (selection list/tree,
    * calendar, selection container) -- Redmine #79233. It is deliberately not folded into
    * {@link #sizePosition}: that helper is registered for every type, and the field is only
    * applied where the assembly info is a titled/compound one (a plain slider already refuses
    * it, see {@link #DEAD_FIELDS}), so aliasing it everywhere would advertise a no-op. Without
    * this the field was genuinely applied and writable through its raw dotted path but had no
    * short name, so {@code list_assembly_properties} never offered it.
    */
   private static void titleHeight(Map<String, String> aliases, String prefix) {
      aliases.put("titleHeight", prefix + ".sizePositionPaneModel.titleHeight");
   }

   /**
    * The Padding pane of the text, chart and gauge dialogs (bugs #76929, #81419): the four insets
    * every one of them applies through {@code setPadding(new Insets(...))}. One helper, so the
    * three types cannot diverge. AssemblyPropertyService refuses a negative inset, which the
    * dialog's own field also refuses.
    */
   private static void padding(Map<String, String> aliases, String prefix) {
      String padding = prefix + ".paddingPaneModel";
      aliases.put("paddingTop", padding + ".top");
      aliases.put("paddingLeft", padding + ".left");
      aliases.put("paddingBottom", padding + ".bottom");
      aliases.put("paddingRight", padding + ".right");
   }

   /**
    * The static-image controls of the image dialog (bug #81419), named as a group container's
    * (#81420) background image is: {@code animateGIF}. {@code staticImageAlpha} is not {@code alpha}:
    * on an image {@code alpha} is already the popup's opacity.
    *
    * @param preview the path of the {@code ImagePreviewPaneModel}.
    */
   private static void staticImage(Map<String, String> aliases, String preview) {
      aliases.put("staticImage", preview + ".selectedImage");
      aliases.put("animateGIF", preview + ".animateGifImage");
      aliases.put("staticImageAlpha", preview + ".alpha");
   }

   /**
    * The measure sub-pane shared by selection list and tree: {@code formula}, {@code showText},
    * {@code showBar} (Redmine #79233; selection list already had them, selection tree did not).
    * {@code measure} is added only for the list, whose alias predates this helper.
    */
   private static void selectionMeasure(Map<String, String> aliases, String measure) {
      aliases.put("formula", measure + ".formula");
      aliases.put("showText", measure + ".showText");
      aliases.put("showBar", measure + ".showBar");
   }

   /**
    * Gauge, text and image all hold a top-level {@code dataOutputPaneModel} — the query/column
    * this output assembly's value binds to. {@code aggregate} is genuinely consumed for all
    * three (not gauge-only — {@code TextPropertyDialogService} and {@code
    * ImagePropertyDialogService} set it from and read it into {@code AggregateFormula} the same
    * way {@code GaugePropertyDialogService} does), so it is safe to alias for all three rather
    * than risking the shadow/projectForwardEnabled "exposes but does nothing" trap.
    *
    * <p>{@code with} (the second column of a two-column formula), {@code nthOperand} (the N/P
    * of an Nth/Pth formula; the pane field is called {@code num}) and {@code magnitude} (the
    * As Is / Thousands / Millions / Billions scale) are read back by all three services as well
    * (Redmine #80464); they were writable only through the raw {@code dataOutputPaneModel.*}
    * path.
    */
   private static void dataOutput(Map<String, String> aliases) {
      aliases.put("table", "dataOutputPaneModel.table");
      aliases.put("column", "dataOutputPaneModel.column");
      aliases.put("aggregate", "dataOutputPaneModel.aggregate");
      aliases.put("with", "dataOutputPaneModel.with");
      aliases.put("nthOperand", "dataOutputPaneModel.num");
      aliases.put("magnitude", "dataOutputPaneModel.magnitude");
   }

   /**
    * The input label pane shared by the four input assemblies that host one -- combobox, slider,
    * spinner and text input (checkbox and radio button show a title bar instead and have no
    * {@code inputLabelPaneModel}). {@code labelPosition} and {@code labelGap} are applied by
    * {@code VSInputService} for all four (Redmine #80464); the position alias must be exactly
    * {@code labelPosition} because the plugin pre-validates that key.
    */
   private static void inputLabel(Map<String, String> aliases) {
      aliases.put("showLabel", "inputLabelPaneModel.showLabel");
      aliases.put("labelText", "inputLabelPaneModel.labelText");
      aliases.put("labelPosition", "inputLabelPaneModel.labelPosition");
      aliases.put("labelGap", "inputLabelPaneModel.labelGap");
   }

   /**
    * Slider, spinner and text input all hold a top-level {@code dataInputPaneModel} — the
    * row/column cell this input assembly's value writes back to. Combobox ALSO has this exact
    * field, but is deliberately NOT routed through this helper: combobox's dropdown-population
    * binding lives at {@code comboboxGeneralPaneModel.listValuesPaneModel...
    * selectionListEditorModel.table}/{@code .column} (see {@link #listInput}), a completely
    * different StyleBI concept that happens to share the field name {@code table} with
    * {@code dataInputPaneModel.table}. Aliasing combobox's {@code dataInputPaneModel} under
    * "table" here would silently collide with that alias and rebind the wrong setting.
    */
   private static void dataInput(Map<String, String> aliases) {
      aliases.put("table", "dataInputPaneModel.table");
      aliases.put("columnValue", "dataInputPaneModel.columnValue");
      aliases.put("rowValue", "dataInputPaneModel.rowValue");
      // "Write Back to Storage": applied by the slider, spinner and text input setters in
      // VSInputService (Redmine #80464).
      aliases.put("writeBackDirectly", "dataInputPaneModel.writeBackDirectly");
   }

   private static Map<String, String> gauge() {
      Map<String, String> aliases = new LinkedHashMap<>();
      outputGeneral(aliases, "gaugeGeneralPaneModel");
      sizePosition(aliases, "gaugeGeneralPaneModel");
      padding(aliases, "gaugeGeneralPaneModel");
      aliases.put("min","gaugeGeneralPaneModel.numberRangePaneModel.min");
      aliases.put("max", "gaugeGeneralPaneModel.numberRangePaneModel.max");
      aliases.put("majorIncrement", "gaugeGeneralPaneModel.numberRangePaneModel.majorIncrement");
      aliases.put("minorIncrement", "gaugeGeneralPaneModel.numberRangePaneModel.minorIncrement");
      aliases.put("showValue", "gaugeAdvancedPaneModel.showValue");
      // Only "face" is applied on write -- setGaugePropertyDialogModel reads facePaneModel.face
      // but never facePaneModel.faceType/.faceIds, despite both having a setter. Left unaliased
      // (not added to a refusal list either, since they were never reachable by a short name
      // before this batch) rather than aliased-then-refused.
      aliases.put("face", "gaugeGeneralPaneModel.facePaneModel.face");
      String range = "gaugeAdvancedPaneModel.rangePaneModel";
      aliases.put("gradient", range + ".gradient");
      aliases.put("rangeValues", range + ".rangeValues");
      aliases.put("rangeColorValues", range + ".rangeColorValues");
      aliases.put("targetValue", range + ".targetValue");

      // Tip pane (Redmine #76516 item 1 follow-up). Gauge has no Data Tip View mode (no
      // TipVSAssemblyInfo.setTipOptionValue/setTipViewValue call anywhere in
      // GaugePropertyDialogService -- only a plain visibility flag plus optional custom text) --
      // "tipOption" here means "show a tooltip at all", independently gating
      // gaugeAssemblyInfo.setTooltipVisible, not a radio choice between tooltip/tipView the way
      // chart's/crosstab's/table's/calcTable's tipOption is. No "alpha"/flyOverViews/tipOnClick
      // for the same reason -- those are specific to the tipView flyover mechanism gauge does
      // not have.
      aliases.put("tooltipVisible", "gaugeGeneralPaneModel.tipPaneModel.tipOption");
      aliases.put("tooltip", "gaugeGeneralPaneModel.tipPaneModel.tipCustomizeDialogModel.customTip");
      aliases.put("tooltipMode", "gaugeGeneralPaneModel.tipPaneModel.tipCustomizeDialogModel.customRB");
      dataOutput(aliases);
      return aliases;
   }

   private static Map<String, String> text() {
      Map<String, String> aliases = new LinkedHashMap<>();
      outputGeneral(aliases, "textGeneralPaneModel");
      sizePosition(aliases, "textGeneralPaneModel");
      aliases.put("alpha", "textGeneralPaneModel.alpha");
      aliases.put("popComponent", "textGeneralPaneModel.popComponent");
      aliases.put("text", "textGeneralPaneModel.textPaneModel.text");
      // Bug #76929: autoSize/embedUrl ("Embed content from URL", see LABELS) were only reachable
      // via get_assembly_properties(raw:true) -- both are genuinely applied by
      // TextPropertyDialogService (textAssemblyInfo.getAutoSizeValue()/getUrlValue() on read,
      // setAutoSizeValue()/setUrlValue() on write).
      aliases.put("autoSize", "textGeneralPaneModel.textPaneModel.autoSize");
      aliases.put("embedUrl", "textGeneralPaneModel.textPaneModel.url");
      // Bug #76929: scaleVertical is the one Text case DEAD_FIELDS's own comment already
      // documents as genuinely live (unlike table/crosstab's dead copy of the same field) --
      // TextPropertyDialogService reads/writes textAssemblyInfo.isScaleVerticalValue() /
      // setScaleVerticalValue() -- but it had no alias of its own here yet.
      aliases.put("scaleVertical", "textGeneralPaneModel.sizePositionPaneModel.scaleVertical");
      // Bug #76929: the "Pop Location" dropdown next to popComponent/alpha above, applied by
      // TextPropertyDialogService via textAssemblyInfo.getPopLocationValue()/setPopLocationValue().
      aliases.put("popLocation", "textGeneralPaneModel.popLocation");
      // Bug #76929: the Padding pane, applied by TextPropertyDialogService via
      // textAssemblyInfo.getPadding().{top,left,bottom,right}.
      padding(aliases, "textGeneralPaneModel");
      // Same shape as gauge()/image() (see gauge()'s comment) -- "tipOption" here predates this
      // ticket and stays as-is for compatibility; "tooltip"/"tooltipMode" are the missing half of
      // the same feature, added now.
      aliases.put("tipOption", "textGeneralPaneModel.tipPaneModel.tipOption");
      aliases.put("tooltip", "textGeneralPaneModel.tipPaneModel.tipCustomizeDialogModel.customTip");
      aliases.put("tooltipMode", "textGeneralPaneModel.tipPaneModel.tipCustomizeDialogModel.customRB");
      dataOutput(aliases);
      return aliases;
   }

   /**
    * The image assembly. Its dialog model and general pane are both Immutables, so every path
    * here crosses at least one immutable level — {@code PropertyPath} rebuilds them through
    * {@code withX} on the way back up.
    */
   private static Map<String, String> image() {
      Map<String, String> aliases = new LinkedHashMap<>();
      outputGeneral(aliases, "imageGeneralPaneModel");
      sizePosition(aliases, "imageGeneralPaneModel");

      // Static image pane and dynamic image (bug #81419). The static controls are applied by
      // setImagePropertyDialogModel (:282-290); the dynamic value only when it is switched on
      // (:346-354), which PatchGuards checks.
      staticImage(aliases, "imageGeneralPaneModel.staticImagePaneModel.imagePreviewPaneModel");
      String dynamic = "imageAdvancedPaneModel.dynamicImagePaneModel";
      aliases.put("dynamicImage", dynamic + ".dynamicImageSelected");
      aliases.put("dynamicImageValue", dynamic + ".dynamicImageValue");

      // Tip pane (Redmine #76516 item 1 follow-up). Same shape as gauge()/text() -- a plain
      // visibility flag plus optional custom text, no Data Tip View/tipView radio option (that
      // would be a different pane entirely: image's own separate "Pop Component" feature,
      // ImageAdvancedPaneModel.popComponent/popOption/popLocation, applied unconditionally by
      // setImagePropertyDialogModel with no gating relation to tipOption at all -- aliased
      // separately below, see "Pop pane").
      aliases.put("tooltipVisible", "imageGeneralPaneModel.tipPaneModel.tipOption");
      aliases.put("tooltip", "imageGeneralPaneModel.tipPaneModel.tipCustomizeDialogModel.customTip");
      aliases.put("tooltipMode", "imageGeneralPaneModel.tipPaneModel.tipCustomizeDialogModel.customRB");

      // Pop pane (Redmine #80464). The same three controls the Composer shows for Text, applied
      // unconditionally by ImagePropertyDialogService.setImagePropertyDialogModel.
      aliases.put("popComponent", "imageAdvancedPaneModel.popComponent");
      aliases.put("popLocation", "imageAdvancedPaneModel.popLocation");
      aliases.put("alpha", "imageAdvancedPaneModel.alpha");

      // Scale pane (Redmine #80464 PR3). Each control is applied by setImagePropertyDialogModel
      // (:360-370); PatchGuards refuses the combinations the Composer disables.
      String scale = "imageAdvancedPaneModel.imageScalePaneModel";
      aliases.put("scaleImage", scale + ".scaleImageChecked");
      aliases.put("maintainAspectRatio", scale + ".maintainAspectRatio");
      aliases.put("tile", scale + ".tile");
      aliases.put("cellGridTop", scale + ".top");
      aliases.put("cellGridLeft", scale + ".left");
      aliases.put("cellGridBottom", scale + ".bottom");
      aliases.put("cellGridRight", scale + ".right");
      dataOutput(aliases);
      return aliases;
   }

   private static Map<String, String> chart() {
      Map<String, String> aliases = new LinkedHashMap<>();
      dataGeneral(aliases, "chartGeneralPaneModel");
      sizePosition(aliases, "chartGeneralPaneModel");
      title(aliases, "chartGeneralPaneModel");
      // Bug #81419: Title Height and Padding (General tab), Enable Drilling and Enable Date
      // Comparison (Advanced tab). Writing dateComparisonEnabled=false also discards the stored
      // date comparison (ChartAdvancedPaneModel.updateChartAdvancedPaneModel); the write
      // reports that. drillEnabled is crosstab's name for the same dialog checkbox.
      titleHeight(aliases, "chartGeneralPaneModel");
      padding(aliases, "chartGeneralPaneModel");
      aliases.put("drillEnabled", "chartAdvancedPaneModel.enableDrilling");
      aliases.put("dateComparisonEnabled", "chartAdvancedPaneModel.dateComparisonEnabled");
      aliases.put("enableAdhocEditing", "chartAdvancedPaneModel.enableAdhocEditing");
      aliases.put("glossyEffect", "chartAdvancedPaneModel.glossyEffect");
      aliases.put("sparkline", "chartAdvancedPaneModel.sparkline");
      aliases.put("sortOthersLast", "chartAdvancedPaneModel.sortOthersLast");
      aliases.put("rankPerGroup", "chartAdvancedPaneModel.rankPerGroup");
      // Readable so a caller can see why ranking-per-group applied the way it did; refused for
      // write below (CHART_READ_ONLY_FLAGS) -- updateChartAdvancedPaneModel never reads it back,
      // same "readable, not writable" shape as projectForwardEnabled further down.
      aliases.put("rankPerGroupLabel", "chartAdvancedPaneModel.rankPerGroupLabel");

      // The plot-options pane's own real, writable leaf fields -- updateChartPlotOptionsPaneModel
      // applies each of these. Deliberately absent: every *Visible/*Enabled/*Supported capability
      // flag, plus mapPolygon/contourEnabled/wordCloud/showPointsLabel/mapboxStyles, none of which
      // updateChartPlotOptionsPaneModel ever reads back -- see CHART_READ_ONLY_FLAGS.
      String plotOptions = "chartAdvancedPaneModel.chartPlotOptionsPaneModel";
      aliases.put("alpha", plotOptions + ".alpha");
      aliases.put("showValues", plotOptions + ".showValues");
      aliases.put("stackValues", plotOptions + ".stackValues");
      aliases.put("showReferenceLine", plotOptions + ".showReferenceLine");
      aliases.put("keepElementInPlot", plotOptions + ".keepElementInPlot");
      aliases.put("bandingXColor", plotOptions + ".bandingXColor");
      aliases.put("bandingXSize", plotOptions + ".bandingXSize");
      aliases.put("bandingYColor", plotOptions + ".bandingYColor");
      aliases.put("bandingYSize", plotOptions + ".bandingYSize");
      aliases.put("backgroundColor", plotOptions + ".backgroundColor");
      aliases.put("showPoints", plotOptions + ".showPoints");
      aliases.put("explodedPie", plotOptions + ".explodedPie");
      aliases.put("fillTimeGap", plotOptions + ".fillTimeGap");
      aliases.put("fillZero", plotOptions + ".fillZero");
      aliases.put("fillGapWithDash", plotOptions + ".fillGapWithDash");
      aliases.put("polygonColor", plotOptions + ".polygonColor");
      aliases.put("mapEmptyColor", plotOptions + ".mapEmptyColor");
      aliases.put("borderColor", plotOptions + ".borderColor");
      aliases.put("paretoLineColor", plotOptions + ".paretoLineColor");
      aliases.put("webMap", plotOptions + ".webMap");
      aliases.put("webMapStyle", plotOptions + ".webMapStyle");
      aliases.put("contourLevels", plotOptions + ".contourLevels");
      aliases.put("contourBandwidth", plotOptions + ".contourBandwidth");
      aliases.put("contourEdgeAlpha", plotOptions + ".contourEdgeAlpha");
      aliases.put("contourCellSize", plotOptions + ".contourCellSize");
      aliases.put("includeParentLabels", plotOptions + ".includeParentLabels");
      aliases.put("applyAestheticsToSource", plotOptions + ".applyAestheticsToSource");
      aliases.put("wordCloudFontScale", plotOptions + ".wordCloudFontScale");
      aliases.put("pieRatio", plotOptions + ".pieRatio");
      aliases.put("barCornerRadius", plotOptions + ".barCornerRadius");
      aliases.put("barRoundAllCorners", plotOptions + ".barRoundAllCorners");
      aliases.put("oneLine", plotOptions + ".oneLine");

      // The line pane — trend lines, grid lines, facet grid. What a user means by "add a trend
      // line" lives here, one pane below the general/advanced panes.
      //
      // Deliberately absent: pointLine and the word-cloud font scale are PlotDescriptor fields
      // that ChartPropertyDialogModel never surfaces, so there is no path to alias. They are not
      // reachable through this engine, and claiming otherwise would be worse than the gap.
      aliases.put("gridLineVisible", "chartLinePaneModel.gridLineVisible");
      aliases.put("innerLineVisible", "chartLinePaneModel.innerLineVisible");
      aliases.put("trendLineType", "chartLinePaneModel.trendLineType");
      aliases.put("trendLineStyle", "chartLinePaneModel.trendLineStyle");
      aliases.put("trendLineColor", "chartLinePaneModel.trendLineColor");
      aliases.put("trendLineVisible", "chartLinePaneModel.trendLineVisible");
      // Bug #81419: the measures the trend line is drawn for. updatePlotTrendLineGrid stores the
      // complement of this list (against the model's own measures) as the excluded measures, so
      // a name that is not one of the chart's measures would be dropped without a word;
      // AssemblyPropertyService refuses it.
      aliases.put("trendLineMeasures", "chartLinePaneModel.trendLineMeasures");
      aliases.put("trendPerColor", "chartLinePaneModel.trendPerColor");
      aliases.put("projectForward", "chartLinePaneModel.projectForward");
      aliases.put("facetGrid", "chartLinePaneModel.facetGrid");
      aliases.put("facetGridColor", "chartLinePaneModel.facetGridColor");
      aliases.put("facetGridVisible", "chartLinePaneModel.facetGridVisible");
      aliases.put("diagonalLineStyle", "chartLinePaneModel.diagonalLineStyle");
      aliases.put("diagonalLineColor", "chartLinePaneModel.diagonalLineColor");
      aliases.put("quadrantGridLineStyle", "chartLinePaneModel.quadrantGridLineStyle");
      aliases.put("quadrantGridLineColor", "chartLinePaneModel.quadrantGridLineColor");
      // Bug #80397: X/Y grid line style and colour. The names follow the Line tab's dialog
      // labels, not the plot axis: ChartLinePaneModel.updatePlotXYGird swaps them when the chart
      // is inverted (cinfo.isInvertedGraph()), so on an inverted chart xGridLine* styles the
      // grid of the plot's Y axis. The style paths are validated by INT_ENUM_DOMAINS; like the
      // other chart line colours, the colour strings are not validated at alias level.
      aliases.put("xGridLineStyle", "chartLinePaneModel.xGridLineStyle");
      aliases.put("xGridLineColor", "chartLinePaneModel.xGridLineColor");
      aliases.put("yGridLineStyle", "chartLinePaneModel.yGridLineStyle");
      aliases.put("yGridLineColor", "chartLinePaneModel.yGridLineColor");
      // Readable so a caller can see WHY projectForward reads back as 0: getPlotComsEnable()
      // zeroes it on read whenever the chart cannot project forward. Exposing the setting without
      // its gate left that looking like a dropped write. Refused for write, with the flags below.
      aliases.put("projectForwardEnabled", "chartLinePaneModel.projectForwardEnabled");

      // General > Tip pane (Redmine #76516 item 1). Mirrors crosstab()'s own tipOption/tipView/
      // alpha/flyOverViews/flyOnClick/tipOnClick block below -- chart's TipPaneModel is the same
      // shared dialog-model type, just nested one level deeper under chartGeneralPaneModel rather
      // than directly under crosstabAdvancedPaneModel. setChartPropertyModel already applies all
      // of these (tipOption/tipView -> assemblyInfo.setTipOptionValue/setTipViewValue,
      // customRB/customTip -> vsChartInfo.setToolTipValue/setCombinedToolTipValue) -- this block
      // only adds the missing alias-table entries, no service-layer change needed.
      //
      // "alpha" is deliberately NOT reused here (unlike crosstab(), which has no competing
      // alpha) -- chart already binds "alpha" to chartPlotOptionsPaneModel.alpha above, a
      // different setting (chart element opacity, not the flyover popup's). Named "tipAlpha"
      // instead so the two do not collide.
      aliases.put("tooltip", "chartGeneralPaneModel.tipPaneModel.tipCustomizeDialogModel.customTip");
      aliases.put("tooltipMode", "chartGeneralPaneModel.tipPaneModel.tipCustomizeDialogModel.customRB");
      // Bug #81419: "Combine tooltip" of a line chart, applied only in the default tooltip mode
      // (ChartPropertyDialogService); the plugin's combinedTipWarning already covers this name.
      aliases.put("combinedTip",
                  "chartGeneralPaneModel.tipPaneModel.tipCustomizeDialogModel.combinedTip");
      aliases.put("tipOption", "chartGeneralPaneModel.tipPaneModel.tipOption");
      aliases.put("tipView", "chartGeneralPaneModel.tipPaneModel.tipView");
      aliases.put("tipAlpha", "chartGeneralPaneModel.tipPaneModel.alpha");
      aliases.put("flyOverViews", "chartGeneralPaneModel.tipPaneModel.flyOverViews");
      aliases.put("flyOnClick", "chartGeneralPaneModel.tipPaneModel.flyOnClick");
      aliases.put("tipOnClick", "chartGeneralPaneModel.tipPaneModel.tipOnClick");
      return aliases;
   }

   private static Map<String, String> table() {
      Map<String, String> aliases = new LinkedHashMap<>();
      dataGeneral(aliases, "tableViewGeneralPaneModel");
      sizePosition(aliases, "tableViewGeneralPaneModel");
      titleHeight(aliases, "tableViewGeneralPaneModel");
      title(aliases, "tableViewGeneralPaneModel");
      aliases.put("maxRows", "tableViewGeneralPaneModel.maxRows");
      aliases.put("submitOnChange", "tableViewGeneralPaneModel.submitOnChange");
      aliases.put("tableStyle", "tableViewGeneralPaneModel.tableStylePaneModel.tableStyle");
      aliases.put("shrink", "tableAdvancedPaneModel.shrink");
      aliases.put("form", "tableAdvancedPaneModel.form");
      aliases.put("enableAdhoc", "tableAdvancedPaneModel.enableAdhoc");
      aliases.put("insert", "tableAdvancedPaneModel.insert");
      aliases.put("del", "tableAdvancedPaneModel.del");
      aliases.put("edit", "tableAdvancedPaneModel.edit");
      aliases.put("writeBack", "tableAdvancedPaneModel.writeBack");

      // General > Tip pane (Redmine #76516 item 1 follow-up) -- same TipPaneModel as chart()/
      // crosstab() below, applied by setTablePropertyModel exactly the same way (with one extra
      // condition: Data Tip View is skipped when this table's own "form" is true -- unrelated to
      // aliasing, so not modeled here; a caller sees tipOption/tipView persist either way and
      // discovers the form interaction from the rendered result, same as any other precondition
      // this engine does not pre-check). No "alpha" collision here, unlike chart().
      aliases.put("tipOption", "tableAdvancedPaneModel.tipPaneModel.tipOption");
      aliases.put("tipView", "tableAdvancedPaneModel.tipPaneModel.tipView");
      aliases.put("alpha", "tableAdvancedPaneModel.tipPaneModel.alpha");
      aliases.put("flyOverViews", "tableAdvancedPaneModel.tipPaneModel.flyOverViews");
      aliases.put("flyOnClick", "tableAdvancedPaneModel.tipPaneModel.flyOnClick");
      aliases.put("tipOnClick", "tableAdvancedPaneModel.tipPaneModel.tipOnClick");
      return aliases;
   }

   private static Map<String, String> crosstab() {
      Map<String, String> aliases = new LinkedHashMap<>();
      dataGeneral(aliases, "tableViewGeneralPaneModel");
      sizePosition(aliases, "tableViewGeneralPaneModel");
      titleHeight(aliases, "tableViewGeneralPaneModel");
      title(aliases, "tableViewGeneralPaneModel");
      aliases.put("tableStyle", "tableViewGeneralPaneModel.tableStylePaneModel.tableStyle");
      // Bug #81419. Writing false discards the stored date comparison, and the dialog's own
      // "unsupported crosstab" notice on enabling is not raised by this path.
      aliases.put("dateComparisonEnabled", "crosstabAdvancedPaneModel.dateComparisonEnabled");
      aliases.put("fillBlankWithZero", "crosstabAdvancedPaneModel.fillBlankWithZero");
      aliases.put("summarySideBySide", "crosstabAdvancedPaneModel.summarySideBySide");
      aliases.put("mergeSpan", "crosstabAdvancedPaneModel.mergeSpan");
      aliases.put("shrink", "crosstabAdvancedPaneModel.shrink");
      aliases.put("drillEnabled", "crosstabAdvancedPaneModel.drillEnabled");
      aliases.put("enableAdhoc", "crosstabAdvancedPaneModel.enableAdhoc");
      aliases.put("sortOthersLast", "crosstabAdvancedPaneModel.sortOthersLast");
      aliases.put("calculateTotal", "crosstabAdvancedPaneModel.calculateTotal");
      aliases.put("tipOption", "crosstabAdvancedPaneModel.tipPaneModel.tipOption");
      aliases.put("tipView", "crosstabAdvancedPaneModel.tipPaneModel.tipView");
      aliases.put("alpha", "crosstabAdvancedPaneModel.tipPaneModel.alpha");
      aliases.put("flyOverViews", "crosstabAdvancedPaneModel.tipPaneModel.flyOverViews");
      aliases.put("flyOnClick", "crosstabAdvancedPaneModel.tipPaneModel.flyOnClick");
      aliases.put("tipOnClick", "crosstabAdvancedPaneModel.tipPaneModel.tipOnClick");
      return aliases;
   }

   private static Map<String, String> selectionList() {
      Map<String, String> aliases = new LinkedHashMap<>();
      dataGeneral(aliases, "selectionGeneralPaneModel");
      sizePosition(aliases, "selectionGeneralPaneModel");
      title(aliases, "selectionGeneralPaneModel");
      selectionGeneral(aliases);
      aliases.put("cellHeight", "selectionGeneralPaneModel.sizePositionPaneModel.cellHeight");
      titleHeight(aliases, "selectionGeneralPaneModel");
      String measure = "selectionListPaneModel.selectionMeasurePaneModel";
      aliases.put("measure", measure + ".measure");
      selectionMeasure(aliases, measure);
      return aliases;
   }

   private static Map<String, String> selectionTree() {
      Map<String, String> aliases = new LinkedHashMap<>();
      dataGeneral(aliases, "selectionGeneralPaneModel");
      sizePosition(aliases, "selectionGeneralPaneModel");
      title(aliases, "selectionGeneralPaneModel");
      selectionGeneral(aliases);
      aliases.put("cellHeight", "selectionGeneralPaneModel.sizePositionPaneModel.cellHeight");
      titleHeight(aliases, "selectionGeneralPaneModel");
      String treeMeasure = "selectionTreePaneModel.selectionMeasurePaneModel";
      // Bug #81544: a Selection List already lists its measure column; the tree's was reachable
      // only by the raw path.
      aliases.put("measure", treeMeasure + ".measure");
      selectionMeasure(aliases, treeMeasure);
      aliases.put("selectChildren", "selectionTreePaneModel.selectChildren");
      aliases.put("mode", "selectionTreePaneModel.mode");
      // Not in selectionGeneral(): SelectionListPropertyDialogService never reads or writes
      // getSingleSelectionLevels() on its own copy of SelectionGeneralPaneModel, even though the
      // field resolves fine there too -- aliasing it in the shared helper would silently accept
      // a value SelectionList discards. SelectionTreePropertyDialogService is the only real
      // reader/writer (setSingleSelectionLevelNames).
      aliases.put("singleSelectionLevels", "selectionGeneralPaneModel.singleSelectionLevels");
      return aliases;
   }

   private static void selectionGeneral(Map<String, String> aliases) {
      aliases.put("showType", "selectionGeneralPaneModel.showType");
      aliases.put("listHeight", "selectionGeneralPaneModel.listHeight");
      aliases.put("sortType", "selectionGeneralPaneModel.sortType");
      aliases.put("singleSelection", "selectionGeneralPaneModel.singleSelection");
      aliases.put("submitOnChange", "selectionGeneralPaneModel.submitOnChange");
      aliases.put("suppressBlank", "selectionGeneralPaneModel.suppressBlank");
      aliases.put("selectFirstItem", "selectionGeneralPaneModel.selectFirstItem");
      aliases.put("quickSwitchAllowed", "selectionGeneralPaneModel.quickSwitchAllowed");
   }

   // ── Phase 3 batch a ───────────────────────────────────────────────────────

   /**
    * Check box, combo box and radio button share a list-values general pane. This is the
    * dropdown/list's own choices query — {@code selectionListEditorModel.table}/{@code .column}
    * — distinct from combobox's separate top-level {@code dataInputPaneModel} (row/column
    * write-back target), which is not routed via {@link #dataInput} and is aliased below under
    * the distinct {@code writeBack*} names; see that method's doc for why the two must not
    * collide under the same alias name.
    *
    * <p>{@code hasInputLabel} covers combobox's own top-level {@code inputLabelPaneModel}
    * (the optional label shown next to the dropdown). Checkbox and radiobutton have no such
    * field on their dialog model at all -- they show their own title bar instead -- so this is
    * declared per caller rather than assumed from the shape the other two parameters share.
    *
    * <p>{@code checkBox} marks the one list type whose Composer dialog differs on the Data pane
    * and the list-values pane (Redmine #80464): it has no write-back Column, Row or Write Back to
    * Storage (the {@code dataInputPaneModel} column/row/writeBackDirectly fields are refused for
    * it, bug #78579), its Target is variables-only (so {@code writeBackTable} is registered but
    * refused unless it names a variable), and it is the only one with Select First Item.
    */
   private static Map<String, String> listInput(String prefix, boolean hasTitle,
                                                 boolean hasInputLabel, boolean checkBox)
   {
      Map<String, String> aliases = new LinkedHashMap<>();
      dataGeneral(aliases, prefix);
      submitOnChange(aliases, prefix);
      sizePosition(aliases, prefix);

      if(hasTitle) {
         title(aliases, prefix);
         // The Title Height / Cell Height controls the size pane shows for exactly the two
         // titled list inputs; VSInputService reads both back for checkbox and radio button.
         titleHeight(aliases, prefix);
         aliases.put("cellHeight", prefix + ".sizePositionPaneModel.cellHeight");
      }

      if(hasInputLabel) {
         inputLabel(aliases);
      }

      // Sort / List Embedded Items Last, shown and applied for all three list types.
      String listValues = prefix + ".listValuesPaneModel";
      aliases.put("sortType", listValues + ".sortType");
      aliases.put("embeddedDataDown", listValues + ".embeddedDataDown");

      if(checkBox) {
         // list-values-pane shows Select First Item only for the check box, and only the check
         // box setter calls setSelectFirstItemValue.
         aliases.put("selectFirstItem", listValues + ".selectFirstItem");
      }

      // Write-back target. Named writeBack* because the plain "table"/"column" aliases below
      // are the list's own query. The check box offers only the Target (its tree is
      // variables-only, VSInputService passes onlyVars=true; AssemblyPropertyService refuses a
      // non-variable table for it), never Column, Row or Write Back (bug #78579).
      aliases.put("writeBackTable", "dataInputPaneModel.table");

      if(!checkBox) {
         aliases.put("writeBackColumn", "dataInputPaneModel.columnValue");
         aliases.put("writeBackRow", "dataInputPaneModel.rowValue");
         aliases.put("writeBackDirectly", "dataInputPaneModel.writeBackDirectly");
      }

      // "embedded"/"query" gate whether the static labels/values (staticLabels/staticValues
      // below) are ever read at render/bind time: VSInputService's setListValues derives
      // sourceType from these two flags alone, defaulting to NONE_SOURCE (labels/values stored
      // but never used) when neither is set. Without a short name, the only way to discover/set
      // "embedded" was get_assembly_properties(raw: true) (Redmine #76699/VFO-016).
      String comboBoxEditor = prefix + ".listValuesPaneModel.comboBoxEditorModel";
      aliases.put("embedded", comboBoxEditor + ".embedded");
      aliases.put("query", comboBoxEditor + ".query");
      // Data type select: shown for all three list types, applied by all three setters.
      aliases.put("dataType", comboBoxEditor + ".dataType");
      // The "Embedded List Values" items (Redmine #80464): parallel String arrays, one entry per
      // item. Not named labels/values, which differ by one letter from the plugin's "value" key
      // (and from the combo box's list-source "column"). Judged by the list guards on the
      // resolved path, and a write implies embedded:true (deriveEmbeddedFromStaticList).
      aliases.put("staticLabels", comboBoxEditor + ".variableListDialogModel.labels");
      aliases.put("staticValues", comboBoxEditor + ".variableListDialogModel.values");

      String editor = comboBoxEditor + ".selectionListDialogModel.selectionListEditorModel";
      aliases.put("table", editor + ".table");
      aliases.put("column", editor + ".column");
      // The query's Value column and its Apply Selection checkbox (Redmine #81537), both shown by
      // the Composer's List Values > Query > Edit dialog and applied by VSInputService for all
      // three list types. "valueColumn" is the column whose values are submitted ("column", the
      // Label column, is the one shown); the write path validates it like "column". The model
      // field is `form`, the inverse of the Apply Selection checkbox
      // (selection-list-editor.component.ts: localForm = !model.form), so the alias is named for
      // the field's own sense (true = Apply Selection UNCHECKED), never "applySelection".
      aliases.put("valueColumn", editor + ".value");
      aliases.put("applySelectionDisabled", editor + ".form");

      return aliases;
   }

   /**
    * The ComboBox-only controls (Redmine #80464). The Composer shows each of them for a combo box
    * alone -- Editable on {@code basic-general-pane} (the model flag {@code showEditableCheckbox}
    * is set by the ComboBox read only), Calendar / Server Time Zone / Minimum and Maximum Date /
    * Default Value under {@code combo-box-editor}'s {@code showCalendar}, and Format Date Values
    * Sent to Query under {@code comboBox && isDateType} -- and {@code VSInputService} reads them
    * back in the ComboBox setters only. The CheckBox and RadioButton setters never do, so the
    * same raw paths are refused there through {@link #DEAD_FIELDS}.
    *
    * <p>{@code editable} resolves to {@code basicGeneralPaneModel.editable}, <b>not</b> the
    * neighbouring {@code basicGeneralPaneModel.enabled} (see {@link #basicGeneral}): the latter
    * is the misnamed leftover nothing reads. {@code noDefault} is deliberately not aliased: the
    * server never reads it (the Composer just clears the default value).
    */
   private static Map<String, String> comboBoxOnly(Map<String, String> aliases, String prefix) {
      aliases.put("editable", prefix + ".generalPropPaneModel.basicGeneralPaneModel.editable");
      aliases.put("queryDateFormat", "dataInputPaneModel.queryDateFormat");
      aliases.put("dateFormatPattern", "dataInputPaneModel.dateFormatPattern");
      String editor = prefix + ".listValuesPaneModel.comboBoxEditorModel";
      aliases.put("calendar", editor + ".calendar");
      aliases.put("serverTZ", editor + ".serverTZ");
      aliases.put("minDate", editor + ".minDate");
      aliases.put("maxDate", editor + ".maxDate");
      aliases.put("defaultValue", editor + ".defaultValue");
      return aliases;
   }

   private static Map<String, String> slider() {
      Map<String, String> aliases = new LinkedHashMap<>();
      dataGeneral(aliases, "sliderGeneralPaneModel");
      submitOnChange(aliases, "sliderGeneralPaneModel");
      sizePosition(aliases, "sliderGeneralPaneModel");
      numericRange(aliases, "sliderGeneralPaneModel");
      aliases.put("snap", "sliderAdvancedPaneModel.snap");
      // sliderLabelPaneModel's own "minimum"/"maximum" are visibility toggles for the min/max
      // value labels -- a different field from numericRangePaneModel's "min"/"max" (the actual
      // range values) aliased above by numericRange(). Named showMin/showMax to keep both
      // reachable under distinct names. sliderLabelPaneModel.showLabel is deliberately NOT
      // aliased here: setSliderPropertyDialogModel hardcodes it true on every read and never
      // reads it back on write -- it is dead, unlike inputLabelPaneModel.showLabel below, which
      // is real.
      String sliderLabel = "sliderAdvancedPaneModel.sliderLabelPaneModel";
      aliases.put("tick", sliderLabel + ".tick");
      aliases.put("currentValue", sliderLabel + ".currentValue");
      aliases.put("label", sliderLabel + ".label");
      aliases.put("showMin", sliderLabel + ".minimum");
      aliases.put("showMax", sliderLabel + ".maximum");
      inputLabel(aliases);
      dataInput(aliases);
      return aliases;
   }

   private static Map<String, String> spinner() {
      Map<String, String> aliases = new LinkedHashMap<>();
      dataGeneral(aliases, "spinnerGeneralPaneModel");
      submitOnChange(aliases, "spinnerGeneralPaneModel");
      sizePosition(aliases, "spinnerGeneralPaneModel");
      numericRange(aliases, "spinnerGeneralPaneModel");
      inputLabel(aliases);
      dataInput(aliases);
      return aliases;
   }

   private static Map<String, String> textInput() {
      Map<String, String> aliases = new LinkedHashMap<>();
      dataGeneral(aliases, "textInputGeneralPaneModel");
      submitOnChange(aliases, "textInputGeneralPaneModel");
      sizePosition(aliases, "textInputGeneralPaneModel");
      inputLabel(aliases);
      // General pane (Redmine #80464). "Placeholder Text" is bound to the model's toolTip and
      // "Default Text" to defaultText (textinput-general-pane). multiLine is live only for the
      // Text input control type (the Composer disables it otherwise; PatchGuards refuses it),
      // inputControl is the Input Control type select, normalized by AssemblyPropertyService.
      aliases.put("placeholderText", "textInputGeneralPaneModel.toolTip");
      aliases.put("defaultText", "textInputGeneralPaneModel.defaultText");
      aliases.put("insetStyle", "textInputGeneralPaneModel.insetStyle");
      aliases.put("multiLine", "textInputGeneralPaneModel.multiLine");
      aliases.put("inputControl", "textInputColumnOptionPaneModel.type");
      // Input Control editor. Each type has its own sub-editor, shown, applied and read back
      // only while that type is selected, so the names carry the type; PatchGuards refuses a
      // write to the editor of a type that is not selected (it would be dropped).
      String option = "textInputColumnOptionPaneModel.";
      for(String[] editor : new String[][] {
         { "text", "textEditorModel" }, { "password", "passwordEditorModel" } })
      {
         aliases.put(editor[0] + "Pattern", option + editor[1] + ".pattern");
         aliases.put(editor[0] + "ErrorMessage", option + editor[1] + ".errorMessage");
      }
      for(String[] editor : new String[][] {
         { "date", "dateEditorModel" }, { "integer", "integerEditorModel" },
         { "float", "floatEditorModel" } })
      {
         aliases.put(editor[0] + "Minimum", option + editor[1] + ".minimum");
         aliases.put(editor[0] + "Maximum", option + editor[1] + ".maximum");
         aliases.put(editor[0] + "ErrorMessage", option + editor[1] + ".errorMessage");
      }
      dataInput(aliases);
      return aliases;
   }

   private static Map<String, String> rangeSlider() {
      Map<String, String> aliases = new LinkedHashMap<>();
      dataGeneral(aliases, "rangeSliderGeneralPaneModel");
      sizePosition(aliases, "rangeSliderGeneralPaneModel");
      // Bug #81419. The Composer enables this field only for a range slider inside a selection
      // container, and the title it sizes shows only there; the plugin warns that a write
      // outside one has no effect (#79154).
      titleHeight(aliases, "rangeSliderGeneralPaneModel");
      title(aliases, "rangeSliderGeneralPaneModel");
      // Not submitOnChange(aliases, ...) -- a range slider keeps the same setting on its own
      // RangeSliderSizePaneModel instead of the shared GeneralPropPaneModel, and it is the
      // size pane's copy that RangeSliderPropertyDialogService reads back on write.
      String rangeSliderSize = "rangeSliderAdvancedPaneModel.rangeSliderSizePaneModel";
      aliases.put("submitOnChange", rangeSliderSize + ".submitOnChange");
      aliases.put("length", rangeSliderSize + ".length");
      aliases.put("logScale", rangeSliderSize + ".logScale");
      aliases.put("upperInclusive", rangeSliderSize + ".upperInclusive");
      // rangeType is a closed int-enum (TimeInfo.YEAR/MONTH/NUMBER/MEMBER/DAY/HOUR/MINUTE/
      // HOUR_OF_DAY/MINUTE_OF_DAY, non-sequential) -- see AssemblyPropertyService's
      // INT_ENUM_DOMAINS entry for this same path, which validates/canonicalizes it.
      aliases.put("rangeType", rangeSliderSize + ".rangeType");
      // rangeSize/maxRangeSize are only written back for certain rangeType/logScale
      // combinations (RangeSliderPropertyDialogService#setTimeInfo), but are real doubles with
      // real setters -- the conditionality is UI/business logic, not a coercion problem.
      aliases.put("rangeSize", rangeSliderSize + ".rangeSize");
      aliases.put("maxRangeSize", rangeSliderSize + ".maxRangeSize");

      // sliderLabelPaneModel's "tick"/"currentValue" and "minimum"/"maximum" (named showMin/
      // showMax here, matching slider()'s own naming) are read and written unconditionally by
      // RangeSliderPropertyDialogService. Unlike slider()'s own sliderLabelPaneModel, "label" and
      // "showLabel" are deliberately NOT aliased here: RangeSliderPropertyDialogService never
      // reads or writes either field (grepped in full, both get and set method bodies) -- they
      // are dead on RangeSlider, not simply ported from Slider's own separate pane instance.
      String rangeSliderLabel = "rangeSliderAdvancedPaneModel.sliderLabelPaneModel";
      aliases.put("tick", rangeSliderLabel + ".tick");
      aliases.put("currentValue", rangeSliderLabel + ".currentValue");
      aliases.put("showMin", rangeSliderLabel + ".minimum");
      aliases.put("showMax", rangeSliderLabel + ".maximum");
      return aliases;
   }

   private static Map<String, String> calendar() {
      Map<String, String> aliases = new LinkedHashMap<>();
      dataGeneral(aliases, "calendarGeneralPaneModel");
      sizePosition(aliases, "calendarGeneralPaneModel");
      titleHeight(aliases, "calendarGeneralPaneModel");
      title(aliases, "calendarGeneralPaneModel");
      aliases.put("showType", "calendarAdvancedPaneModel.showType");
      aliases.put("viewMode", "calendarAdvancedPaneModel.viewMode");
      aliases.put("daySelection", "calendarAdvancedPaneModel.daySelection");
      aliases.put("singleSelection", "calendarAdvancedPaneModel.singleSelection");
      aliases.put("submitOnChange", "calendarAdvancedPaneModel.submitOnChange");
      // min/max are DynamicValueModel beans; PropertyPath coerces a bare string (or a
      // {value,type,dataType} object) into one, so a plain "2022-05-12" works as a value.
      aliases.put("min", "calendarAdvancedPaneModel.min");
      aliases.put("max", "calendarAdvancedPaneModel.max");
      //
      // calendarDataPaneModel (table, additional tables, column) is the calendar's data source:
      // set_selection_source owns it, and AssemblyPropertyService refuses a raw write to it
      // (SelectionSourceGuard, bug #78480), so it has no alias here.
      return aliases;
   }

   private static Map<String, String> tab() {
      Map<String, String> aliases = new LinkedHashMap<>();
      dataGeneral(aliases, "tabGeneralPaneModel");
      sizePosition(aliases, "tabGeneralPaneModel");
      // The tab list dialog (Redmine #81420). labels is paired with assemblies by position and
      // PatchGuards refuses a write that would break the pairing; the order itself is not an
      // alias because it moves both lists at once: edit(op:'reorder_container_children').
      aliases.put("tabLabels", "tabGeneralPaneModel.tabListPaneModel.labels");
      aliases.put("bottomTabs", "tabGeneralPaneModel.bottomTabs");
      return aliases;
   }

   private static void numericRange(Map<String, String> aliases, String prefix) {
      // The pane is numericRangePaneModel here and numberRangePaneModel on a gauge, with
      // maximum/minimum rather than max/min. The short names hide that.
      aliases.put("min", prefix + ".numericRangePaneModel.minimum");
      aliases.put("max", prefix + ".numericRangePaneModel.maximum");
      aliases.put("increment", prefix + ".numericRangePaneModel.increment");
   }

   // ── Phase 3 batch b ───────────────────────────────────────────────────────

   private static Map<String, String> calcTable() {
      Map<String, String> aliases = new LinkedHashMap<>();
      dataGeneral(aliases, "tableViewGeneralPaneModel");
      sizePosition(aliases, "tableViewGeneralPaneModel");
      titleHeight(aliases, "tableViewGeneralPaneModel");
      title(aliases, "tableViewGeneralPaneModel");
      aliases.put("tableStyle", "tableViewGeneralPaneModel.tableStylePaneModel.tableStyle");
      aliases.put("shrink", "calcTableAdvancedPaneModel.shrink");
      aliases.put("fillBlankWithZero", "calcTableAdvancedPaneModel.fillBlankWithZero");
      aliases.put("sortOthersLast", "calcTableAdvancedPaneModel.sortOthersLast");
      aliases.put("headerRowCount", "calcTableAdvancedPaneModel.headerRowCount");
      aliases.put("headerColCount", "calcTableAdvancedPaneModel.headerColCount");
      // Bug #81419: like the header counts, applying a trailer count re-types the existing
      // cells (CalcTablePropertyDialogService derives each cell's old row type from the old
      // header and trailer counts).
      aliases.put("trailerRowCount", "calcTableAdvancedPaneModel.trailerRowCount");
      aliases.put("trailerColCount", "calcTableAdvancedPaneModel.trailerColCount");

      // General > Tip pane (Redmine #76516 item 1 follow-up) -- same TipPaneModel as chart()/
      // crosstab()/table() above, applied by setCalcTablePropertyModel exactly the same way. No
      // "alpha" collision here.
      aliases.put("tipOption", "calcTableAdvancedPaneModel.tipPaneModel.tipOption");
      aliases.put("tipView", "calcTableAdvancedPaneModel.tipPaneModel.tipView");
      aliases.put("alpha", "calcTableAdvancedPaneModel.tipPaneModel.alpha");
      aliases.put("flyOverViews", "calcTableAdvancedPaneModel.tipPaneModel.flyOverViews");
      aliases.put("flyOnClick", "calcTableAdvancedPaneModel.tipPaneModel.flyOnClick");
      aliases.put("tipOnClick", "calcTableAdvancedPaneModel.tipPaneModel.tipOnClick");
      return aliases;
   }

   private static Map<String, String> groupContainer() {
      Map<String, String> aliases = new LinkedHashMap<>();
      // Note the pane accessor is groupContainerGeneralPane — no "Model" suffix, unlike every
      // other type. Another reason these paths are declared rather than derived.
      basicGeneral(aliases, "groupContainerGeneralPane.generalPropPane");
      sizePosition(aliases, "groupContainerGeneralPane");

      // Background image and scale panes (Redmine #81420). Same names as image(), applied by
      // setGroupContainerPropertyDialogModel and refused by PatchGuards in the same combinations
      // the shared image-scale-pane disables. Note imageScalePane is a top-level pane of the
      // dialog model, not under groupContainerGeneralPane. The picked image stays a raw path, as
      // on image(), because its value must name a node of the dialog's image tree.
      String image = "groupContainerGeneralPane.staticImagePane.imagePreviewPaneModel";
      aliases.put("alpha", image + ".alpha");
      aliases.put("animateGIF", image + ".animateGifImage");
      // Bug #81419: the picked image, which #81420 left as a raw path. PatchGuards'
      // selected-image check (AssemblyPropertyService.requireKnownSelectedImage) keys on the
      // path suffix, so the name reaches it too.
      aliases.put("staticImage", image + ".selectedImage");
      String scale = "imageScalePane";
      aliases.put("scaleImage", scale + ".scaleImageChecked");
      aliases.put("maintainAspectRatio", scale + ".maintainAspectRatio");
      aliases.put("tile", scale + ".tile");
      aliases.put("cellGridTop", scale + ".top");
      aliases.put("cellGridLeft", scale + ".left");
      aliases.put("cellGridBottom", scale + ".bottom");
      aliases.put("cellGridRight", scale + ".right");
      return aliases;
   }

   /**
    * Line, oval and rectangle share {@code ShapeGeneralPaneModel} (name/visible/primary,
    * size/position) but otherwise have three genuinely different dialogs -- a single shared
    * alias set here (the previous {@code shape()}) left every one of those type-specific panes
    * reachable only through {@code get_assembly_properties(raw:true)} (bug #76929). Confirmed
    * field-by-field against {@code LinePropertyDialogService}/{@code OvalPropertyDialogService}/
    * {@code RectanglePropertyDialogService}'s get/set methods -- every alias below is genuinely
    * read and written back by its own type's service.
    */
   private static Map<String, String> line() {
      Map<String, String> aliases = new LinkedHashMap<>();
      shapeGeneral(aliases, "shapeGeneralPaneModel");
      sizePosition(aliases, "shapeGeneralPaneModel");
      // Genuinely applied only for Line -- LinePropertyDialogService reads/writes
      // basicGeneralPaneModel.isShadow()/setShadow() directly, a plain on/off toggle. This is a
      // different, simpler mechanism from Oval/Rectangle's own shadowPropPaneModel below (color/
      // alpha/direction/distance/blur) -- their dialog services never read this field back at
      // all, so it stays out of shapeGeneral(), which the three types still share.
      aliases.put("shadow", "shapeGeneralPaneModel.basicGeneralPaneModel.shadow");
      String linePane = "linePropertyPaneModel";
      aliases.put("lineColor", linePane + ".linePropPaneModel.color");
      aliases.put("lineColorValue", linePane + ".linePropPaneModel.colorValue");
      aliases.put("lineStyle", linePane + ".linePropPaneModel.style");
      // The arrowhead dropdowns at each end of the line (line-property-pane.component.html's
      // "Begin"/"End").
      aliases.put("beginArrow", linePane + ".begin");
      aliases.put("endArrow", linePane + ".end");
      return aliases;
   }

   private static Map<String, String> oval() {
      Map<String, String> aliases = new LinkedHashMap<>();
      shapeGeneral(aliases, "shapeGeneralPaneModel");
      sizePosition(aliases, "shapeGeneralPaneModel");
      shapeFillLineShadow(aliases, "ovalPropertyPaneModel");
      return aliases;
   }

   private static Map<String, String> rectangle() {
      Map<String, String> aliases = new LinkedHashMap<>();
      shapeGeneral(aliases, "shapeGeneralPaneModel");
      sizePosition(aliases, "shapeGeneralPaneModel");
      shapeFillLineShadow(aliases, "rectanglePropertyPaneModel");
      // Rectangle-only -- neither Line's nor Oval's dialog model has a "Round Corner" concept.
      aliases.put("radius", "rectanglePropertyPaneModel.radius");
      return aliases;
   }

   /**
    * Oval and Rectangle's shared Line/Fill/Shadow tabs — identical shape and identical
    * apply-method behavior on both, confirmed against both services (bug #76929).
    *
    * <p>{@code gradientColor} (the Fill tab's gradient checkbox+stops) is deliberately not
    * aliased here: it is a whole nested {@code GradientColor} object, not a scalar leaf, so it is
    * reached through the raw dotted path instead (e.g.
    * {@code ovalPropertyPaneModel.fillPropPaneModel.gradientColor}) -- {@link PropertyPath} now
    * builds that bean directly from a JSON object.
    */
   private static void shapeFillLineShadow(Map<String, String> aliases, String prefix) {
      aliases.put("lineColor", prefix + ".linePropPaneModel.color");
      aliases.put("lineColorValue", prefix + ".linePropPaneModel.colorValue");
      aliases.put("lineStyle", prefix + ".linePropPaneModel.style");
      aliases.put("fillColor", prefix + ".fillPropPaneModel.color");
      aliases.put("fillColorValue", prefix + ".fillPropPaneModel.colorValue");
      aliases.put("fillAlpha", prefix + ".fillPropPaneModel.alpha");
      aliases.put("shadowApply", prefix + ".shadowPropPaneModel.apply");
      aliases.put("shadowColor", prefix + ".shadowPropPaneModel.color");
      aliases.put("shadowAlpha", prefix + ".shadowPropPaneModel.alpha");
      aliases.put("shadowDirection", prefix + ".shadowPropPaneModel.direction");
      aliases.put("shadowDistance", prefix + ".shadowPropPaneModel.distance");
      aliases.put("shadowBlur", prefix + ".shadowPropPaneModel.blur");
   }

   private static Map<String, String> selectionContainer() {
      Map<String, String> aliases = new LinkedHashMap<>();
      dataGeneral(aliases, "selectionContainerGeneralPaneModel");
      sizePosition(aliases, "selectionContainerGeneralPaneModel");
      titleHeight(aliases, "selectionContainerGeneralPaneModel");
      title(aliases, "selectionContainerGeneralPaneModel");
      aliases.put("showCurrentSelection",
         "selectionContainerGeneralPaneModel.showCurrentSelection");
      aliases.put("adhocEnabled", "selectionContainerGeneralPaneModel.adhocEnabled");
      return aliases;
   }

   private static Map<String, String> submit() {
      Map<String, String> aliases = new LinkedHashMap<>();
      dataGeneral(aliases, "submitGeneralPaneModel");
      sizePosition(aliases, "submitGeneralPaneModel");
      aliases.put("label", "submitGeneralPaneModel.labelPropPaneModel.label");
      return aliases;
   }

   /**
    * An embedded viewsheet assembly, mirroring the native "Viewsheet Properties" dialog
    * (bug #80150): Name, Visible, Visible in External Viewsheets, and Top/Left. The model has no
    * wrapper pane, so the paths are written out rather than built with {@link #basicGeneral}
    * (which adds {@code enabled}/{@code refresh}, neither of which this dialog has). width/height
    * are listed so a read shows the effective size, but are write-refused, see
    * {@link #DEAD_FIELDS}. The Script tab stays with update_script, and the asset path is
    * read-only (read_viewsheet_model embeddedPath/embeddedScope).
    */
   private static Map<String, String> embeddedViewsheet() {
      Map<String, String> aliases = new LinkedHashMap<>();
      String basic = "generalPropPaneModel.basicGeneralPaneModel";
      aliases.put("name", basic + ".name");
      aliases.put("visible", basic + ".visible");
      aliases.put("primary", basic + ".primary");
      aliases.put("top", "sizePositionPaneModel.top");
      aliases.put("left", "sizePositionPaneModel.left");
      aliases.put("width", "sizePositionPaneModel.width");
      aliases.put("height", "sizePositionPaneModel.height");
      return aliases;
   }

   // ── the viewsheet's own properties ────────────────────────────────────────

   /**
    * {@code VSOptionsPaneModel} has no name field of its own — {@code alias} is the viewsheet
    * asset's display name, writable here exactly as {@code set_worksheet_properties} already
    * exposes it for the sibling worksheet type. Of {@code screensPane} only the six screen-sizing
    * scalars are aliased; device layouts and the print layout are their own capability
    * ({@code manage_device_layout}, {@code set_print_layout}), not a corner of this one.
    * {@code vsScriptPane} is excluded from the vocabulary the same way — see {@link #resolveForWrite} for why both write-refuse, and why
    * {@code filtersPane}/{@code localizationPane} are listed here (readable) but still refuse a
    * write.
    */
   private static Map<String, String> viewsheet() {
      Map<String, String> aliases = new LinkedHashMap<>();
      aliases.put("alias", "vsOptionsPane.alias");
      aliases.put("desc", "vsOptionsPane.desc");
      aliases.put("maxRows", "vsOptionsPane.maxRows");
      aliases.put("snapGrid", "vsOptionsPane.snapGrid");
      aliases.put("useMetaData", "vsOptionsPane.useMetaData");
      aliases.put("promptForParams", "vsOptionsPane.promptForParams");
      aliases.put("selectionAssociation", "vsOptionsPane.selectionAssociation");
      aliases.put("createMv", "vsOptionsPane.createMv");
      aliases.put("serverSideUpdate", "vsOptionsPane.serverSideUpdate");
      aliases.put("touchInterval", "vsOptionsPane.touchInterval");
      aliases.put("maxRowsWarning", "vsOptionsPane.maxRowsWarning");
      aliases.put("hideNotifications", "vsOptionsPane.hideNotifications");
      aliases.put("listOnPortalTree", "vsOptionsPane.listOnPortalTree");
      aliases.put("targetScreen", "screensPane.targetScreen");
      aliases.put("templateWidth", "screensPane.templateWidth");
      aliases.put("templateHeight", "screensPane.templateHeight");
      aliases.put("scaleToScreen", "screensPane.scaleToScreen");
      aliases.put("fitToWidth", "screensPane.fitToWidth");
      aliases.put("balancePadding", "screensPane.balancePadding");
      // The "Customize" button under Prompt for Parameters (Redmine #76739) — a plain
      // String[]/String[] pair on ViewsheetParametersDialogModel, genuinely applied by
      // setViewsheetInfo via ViewsheetSettingsService.setViewsheetParameterInfo. Unlike
      // selectDataSourceDialogModel.dataSource below, this needs no resolution step -- a bare
      // JSON array of parameter names coerces onto String[] the same way any other array-typed
      // leaf does (see PropertyPath.coerce) -- so a plain alias is enough.
      aliases.put("enabledParameters",
                  "vsOptionsPane.viewsheetParametersDialogModel.enabledParameters");
      aliases.put("disabledParameters",
                  "vsOptionsPane.viewsheetParametersDialogModel.disabledParameters");
      // filtersPane and localizationPane are deliberately NOT aliased.
      //
      // They are whole object graphs rather than properties: aliasing them made every list/get
      // response carry the entire localization component tree -- ~350 lines on a small sheet, and
      // it grows with assembly count. Reading them is what `raw: true` is for; their two writable
      // lists (FILTERS_SHARED_PATH, LOCALIZED_PATH) are written by raw path through
      // SheetPaneListWriter; resolveForWrite refuses every other path under the panes, since it
      // matches on the path rather than on membership in this map.
      // width/height/preview are deliberately absent. They are not sheet state: getViewsheetInfo
      // never populates them, so they read back as the Immutables defaults 0/0/false, and
      // setViewsheetInfo reads them only to size a one-off refresh. Writing one reported success
      // and changed nothing -- the silent no-op this layer exists to prevent -- and preview:true
      // additionally reached VSEventUtil.clearScale, discarding assembly scaling as a side effect
      // of "setting a property".
      //
      // onDemandMvEnabled is absent for the same reason: it is a capability flag computed in the
      // getter from SreeEnv, never read by the setter. createMv is the real property.
      //
      // selectDataSourceDialogModel.dataSource -- the Options dialog's "Select"/"Clear" data
      // source buttons -- is deliberately NOT aliased here either (Redmine #76739), even though
      // setViewsheetInfo genuinely applies it. Every alias in this vocabulary is a plain scalar
      // leaf value PropertyPath.coerce can build from JSON alone; this field needs a resolved,
      // permission-checked AssetEntry instead, the same resolution attach_base_worksheet and
      // create_viewsheet already share (ViewsheetAssemblyAgentController.resolveDataSourceEntry).
      // set_viewsheet_data_source is the dedicated tool for that -- see
      // ViewsheetAssemblyAgentController.setDataSource / SheetPropertyService.setDataSource.
      return aliases;
   }
}
