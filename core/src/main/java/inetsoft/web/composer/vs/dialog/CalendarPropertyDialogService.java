/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

package inetsoft.web.composer.vs.dialog;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.cluster.*;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.WorksheetEngine;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.Catalog;
import inetsoft.util.Tool;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.composer.model.vs.*;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.composer.vs.objects.controller.VSTrapService;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.service.*;
import org.springframework.stereotype.Service;

import java.awt.*;
import java.security.Principal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
@ClusterProxy
public class CalendarPropertyDialogService {

   public CalendarPropertyDialogService(VSObjectPropertyService vsObjectPropertyService,
                                        VSOutputService vsOutputService,
                                        VSDialogService dialogService,
                                        ViewsheetService viewsheetService,
                                        VSTrapService trapService,
                                        VSAssemblyInfoHandler assemblyInfoHandler,
                                        QueryManagerService queryManagerService)
   {
      this.vsObjectPropertyService = vsObjectPropertyService;
      this.vsOutputService = vsOutputService;
      this.dialogService = dialogService;
      this.viewsheetService = viewsheetService;
      this.trapService = trapService;
      this.assemblyInfoHandler = assemblyInfoHandler;
      this.queryManagerService = queryManagerService;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public CalendarPropertyDialogModel getCalendarPropertyModel(@ClusterProxyKey String runtimeId,
                                                               String objectId, Principal principal) throws Exception
   {
      RuntimeViewsheet rvs;
      Viewsheet vs;
      CalendarVSAssembly calendarAssembly;
      CalendarVSAssemblyInfo calendarAssemblyInfo;

      try {
         rvs = viewsheetService.getViewsheet(runtimeId, principal);
         vs = rvs.getViewsheet();
         calendarAssembly = (CalendarVSAssembly) vs.getAssembly(objectId);
         calendarAssemblyInfo = (CalendarVSAssemblyInfo) calendarAssembly.getVSAssemblyInfo();
      }
      catch(Exception e) {
         throw e;
      }

      CalendarPropertyDialogModel result = new CalendarPropertyDialogModel();
      CalendarGeneralPaneModel calendarGeneralPane = result.getCalendarGeneralPaneModel();
      TitlePropPaneModel titlePropPaneModel = calendarGeneralPane.getTitlePropPaneModel();
      SizePositionPaneModel sizePositionPaneModel =
         calendarGeneralPane.getSizePositionPaneModel();
      GeneralPropPaneModel generalPropPaneModel =
         calendarGeneralPane.getGeneralPropPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel =
         generalPropPaneModel.getBasicGeneralPaneModel();
      CalendarDataPaneModel calendarDataPaneModel = result.getCalendarDataPaneModel();
      CalendarAdvancedPaneModel calendarAdvancedPaneModel =
         result.getCalendarAdvancedPaneModel();
      VSAssemblyScriptPaneModel.Builder vsAssemblyScriptPaneModel =
         VSAssemblyScriptPaneModel.builder();

      titlePropPaneModel.setVisible(calendarAssemblyInfo.getTitleVisibleValue());
      titlePropPaneModel.setTitle(calendarAssemblyInfo.getTitleValue());

      Point pos = dialogService.getAssemblyPosition(calendarAssemblyInfo, vs);
      Dimension size = dialogService.getAssemblySize(calendarAssemblyInfo, vs);

      sizePositionPaneModel.setPositions(pos, size);
      sizePositionPaneModel.setTitleHeight(
         VSDensityDefaults.titleHeight(calendarAssemblyInfo, calendarAssemblyInfo.getTitleHeightValue()));
      sizePositionPaneModel.setTitleHeightFollowsDensity(
         calendarAssemblyInfo.getVizMark() == null ? null :
            !calendarAssemblyInfo.isUserTitleHeight());
      sizePositionPaneModel.setContainer(calendarAssembly.getContainer() != null);
      // a dropdown draws no stored height, and the rule's 300 width would squeeze a double calendar
      VSDialogService.readSizeFollowsDensity(calendarAssemblyInfo, sizePositionPaneModel,
         calendarAssemblyInfo.getShowTypeValue() == CalendarVSAssemblyInfo.CALENDAR_SHOW_TYPE &&
            calendarAssemblyInfo.getViewModeValue() == CalendarVSAssemblyInfo.SINGLE_CALENDAR_MODE);

      generalPropPaneModel.setShowEnabledGroup(true);
      generalPropPaneModel.setEnabled(calendarAssemblyInfo.getEnabledValue());

      basicGeneralPaneModel.setName(calendarAssemblyInfo.getAbsoluteName());
      basicGeneralPaneModel.setPrimary(calendarAssemblyInfo.isPrimary());
      basicGeneralPaneModel.setVisible(calendarAssemblyInfo.getVisibleValue());
      basicGeneralPaneModel.setObjectNames(this.vsObjectPropertyService.getObjectNames(
         vs, calendarAssemblyInfo.getAbsoluteName()));

      calendarDataPaneModel.setTargetTree(
         this.vsOutputService.getCalendarTablesTree(rvs, principal));
      calendarDataPaneModel.setGrayedOutFields(assemblyInfoHandler.getGrayedOutFields(rvs));
      final String selectedTable = calendarAssemblyInfo.getFirstTableName();
      calendarDataPaneModel.setSelectedTable(selectedTable);
      calendarDataPaneModel.setAdditionalTables(calendarAssemblyInfo.getAdditionalTableNames());
      ColumnRef columnRef = (ColumnRef) calendarAssemblyInfo.getDataRef();

      if(columnRef != null) {
         OutputColumnRefModel columnModel = new OutputColumnRefModel();
         columnModel.setEntity(columnRef.getEntity());
         columnModel.setAttribute(columnRef.getAttribute());
         columnModel.setDataType(columnRef.getDataType());
         columnModel.setRefType(columnRef.getRefType());
         columnModel.setTable(selectedTable);
         calendarDataPaneModel.setSelectedColumn(columnModel);
      }

      int viewMode = calendarAssemblyInfo.getViewModeValue();
      calendarAdvancedPaneModel.setShowType(calendarAssemblyInfo.getShowTypeValue());
      calendarAdvancedPaneModel.setViewMode(viewMode);
      calendarAdvancedPaneModel.setYearView(calendarAssemblyInfo.getYearViewValue());
      calendarAdvancedPaneModel.setDaySelection(
         calendarAssemblyInfo.getDaySelectionValue());
      calendarAdvancedPaneModel.setSingleSelection(
         calendarAssemblyInfo.getSingleSelectionValue());
      // a Classic double calendar never submits on change; for a Date field "double" is the
      // Date range mode, which keeps the stored value
      boolean classicDouble = viewMode == CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE &&
         !calendarAssemblyInfo.isDateField();
      calendarAdvancedPaneModel.setSubmitOnChange(
         !classicDouble && calendarAssemblyInfo.getSubmitOnChangeValue());
      calendarAdvancedPaneModel.setDateControl(calendarAssemblyInfo.getDateControlValue());
      calendarAdvancedPaneModel.setQuickRangeBuiltIns(
         new ArrayList<>(calendarAssemblyInfo.getQuickRangeBuiltIns()));
      calendarAdvancedPaneModel.setDefaultQuickRange(calendarAssemblyInfo.getQuickRangeToken());
      calendarAdvancedPaneModel.setFiscalYearStartMonth(
         calendarAssemblyInfo.getFiscalYearStartMonthValue());
      calendarAdvancedPaneModel.setFiscalYearStartDay(
         calendarAssemblyInfo.getFiscalYearStartDayValue());
      calendarAdvancedPaneModel.setQuickRangeEntries(
         calendarAssemblyInfo.getQuickRangeEntriesValue().stream()
            .map(CalendarQuickRangeEntry::toMap).collect(Collectors.toList()));
      calendarAdvancedPaneModel.setToday(CalendarQuickRange.current().today().toString());
      calendarAdvancedPaneModel.setFirstDayOfWeek(
         Tool.getFirstDayOfWeek() - java.util.Calendar.SUNDAY);
      calendarAdvancedPaneModel.setMin(new DynamicValueModel(calendarAssemblyInfo.getMinValue()));
      calendarAdvancedPaneModel.setMax(new DynamicValueModel(calendarAssemblyInfo.getMaxValue()));

      vsAssemblyScriptPaneModel.scriptEnabled(calendarAssemblyInfo.isScriptEnabled());
      vsAssemblyScriptPaneModel.expression(
         calendarAssemblyInfo.getScript() == null ?
            "" : calendarAssemblyInfo.getScript());
      result.setVsAssemblyScriptPaneModel(vsAssemblyScriptPaneModel.build());
      result.setRevision(rvs.getWriteRevision());

      return result;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public VSTableTrapModel checkVSTrap(@ClusterProxyKey String runtimeId,
                                       CalendarPropertyDialogModel value, String objectId,
                                       Principal principal) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      CalendarVSAssembly calendar = (CalendarVSAssembly) rvs.getViewsheet().getAssembly(objectId);

      if(calendar == null) {
         return VSTableTrapModel.builder()
            .showTrap(false)
            .build();
      }

      VSAssemblyInfo oldAssemblyInfo = (VSAssemblyInfo) Tool.clone(calendar.getVSAssemblyInfo());
      CalendarVSAssemblyInfo info =
         (CalendarVSAssemblyInfo) Tool.clone(calendar.getVSAssemblyInfo());
      CalendarDataPaneModel calendarDataPaneModel = value.getCalendarDataPaneModel();

      OutputColumnRefModel selectedColumn = calendarDataPaneModel.getSelectedColumn();

      if(selectedColumn == null) {
         info.setDataRef(null);
      }
      else {
         String firstTable = VSUtil.getTableName(calendarDataPaneModel.getSelectedTable());
         List<String> additionalNames =
            calendarDataPaneModel.getAdditionalTables().stream()
               .map(VSUtil::getTableName)
               .collect(Collectors.toList());
         // a cube table is resolved from its data source without a permission check, so
         // check a newly bound one before it is set (Bug #77427)
         queryManagerService.checkNewCubeTablesReadPermission(
            firstTable, additionalNames, info.getTableNames(), principal);
         info.setFirstTableName(firstTable);
         info.setAdditionalTableNames(additionalNames);
         AttributeRef aRef = new AttributeRef(selectedColumn.getEntity(),
                                              selectedColumn.getAttribute());
         aRef.setRefType(selectedColumn.getRefType());
         ColumnRef cRef = new ColumnRef(aRef);
         cRef.setDataType(selectedColumn.getDataType());
         info.setDataRef(cRef);
      }

      rvs.getViewsheet().getAssembly(objectId).setVSAssemblyInfo(info);
      VSTableTrapModel trap = trapService.checkTrap(rvs, oldAssemblyInfo, info);
      rvs.getViewsheet().getAssembly(objectId).setVSAssemblyInfo(oldAssemblyInfo);

      return trap;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void setCalendarPropertyModel(@ClusterProxyKey String runtimeId, String objectId,
                                        CalendarPropertyDialogModel value, String linkUri,
                                        Principal principal, CommandDispatcher commandDispatcher) throws Exception
   {
      RuntimeViewsheet viewsheet;
      CalendarVSAssemblyInfo info;

      try {
         viewsheet = viewsheetService.getViewsheet(runtimeId, principal);
         CalendarVSAssembly calendarAssembly = (CalendarVSAssembly)
            viewsheet.getViewsheet().getAssembly(objectId);
         info = (CalendarVSAssemblyInfo)
            Tool.clone(calendarAssembly.getVSAssemblyInfo());
      }
      catch(Exception e) {
         throw e;
      }

      CalendarGeneralPaneModel calendarGeneralPane = value.getCalendarGeneralPaneModel();
      TitlePropPaneModel titlePropPaneModel = calendarGeneralPane.getTitlePropPaneModel();
      SizePositionPaneModel sizePositionPaneModel =
         calendarGeneralPane.getSizePositionPaneModel();
      GeneralPropPaneModel generalPropPaneModel = calendarGeneralPane.getGeneralPropPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel = generalPropPaneModel.getBasicGeneralPaneModel();
      CalendarDataPaneModel calendarDataPaneModel = value.getCalendarDataPaneModel();
      CalendarAdvancedPaneModel calendarAdvancedPaneModel = value.getCalendarAdvancedPaneModel();
      VSAssemblyScriptPaneModel vsAssemblyScriptPaneModel = value.getVsAssemblyScriptPaneModel();

      info.setTitleVisibleValue(titlePropPaneModel.isVisible());
      info.setTitleValue(titlePropPaneModel.getTitle());

      // the dialog resizes the box itself on a show type or view mode switch, so that size is
      // neither reset to the density size nor recorded as the author's
      boolean switched = calendarAdvancedPaneModel.getShowType() != info.getShowTypeValue() ||
         calendarAdvancedPaneModel.getViewMode() != info.getViewModeValue();
      Boolean followsSize = sizePositionPaneModel.getSizeFollowsDensity();

      // the Date field (Bug #85437): a Mode change never changes the width or the height, and
      // switching Control keeps the size; the height is at least the closed field height
      String newKind = calendarAdvancedPaneModel.getDateControl();
      boolean kindGiven = newKind != null;
      boolean wasField = info.isDateField();
      boolean willBeField = kindGiven ?
         CalendarVSAssemblyInfo.DATE_CONTROL_FIELD.equalsIgnoreCase(newKind.trim()) : wasField;
      boolean modeChanged = calendarAdvancedPaneModel.getViewMode() != info.getViewModeValue();
      boolean keepBox = kindGiven && (wasField != willBeField || willBeField && modeChanged);
      Dimension keptSize = new Dimension(info.getPixelSize());

      if(keepBox) {
         // the stored box is kept as it is, only the position part of the dialog applies
         info.setPixelSize(keptSize);
      }
      else if(switched) {
         dialogService.setAssemblySize(info, sizePositionPaneModel);

         // an untick never resizes, so it holds through the switch
         if(Boolean.FALSE.equals(followsSize)) {
            info.setUserSize(true);
         }
      }
      else {
         // Apply keeps the dialog open, so a tick can predate a switch to dropdown or double
         if(Boolean.TRUE.equals(followsSize) &&
            (calendarAdvancedPaneModel.getShowType() != CalendarVSAssemblyInfo.CALENDAR_SHOW_TYPE ||
             calendarAdvancedPaneModel.getViewMode() != CalendarVSAssemblyInfo.SINGLE_CALENDAR_MODE))
         {
            sizePositionPaneModel.setSizeFollowsDensity(null);
         }

         // only ticking moves a box; one already following keeps its size, and the locked fields
         // can still hold a size from before an Apply
         boolean keepSize = Boolean.TRUE.equals(sizePositionPaneModel.getSizeFollowsDensity()) &&
            info.followsDensitySize();

         if(!keepSize) {
            Dimension shownSize =
               new Dimension(dialogService.getAssemblySize(info, viewsheet.getViewsheet()));
            VSDialogService.applyDensitySize(info, sizePositionPaneModel);
            dialogService.setAssemblySize(info, sizePositionPaneModel);
            VSDialogService.recordAuthorSize(info, sizePositionPaneModel, shownSize);
         }
      }

      dialogService.setAssemblyPosition(info, sizePositionPaneModel);
      Boolean followsDensity = sizePositionPaneModel.getTitleHeightFollowsDensity();

      if(followsDensity == null) {
         if(sizePositionPaneModel.getTitleHeight() != info.getTitleHeightValue()) {
            info.setUserTitleHeight(true);
            info.setTitleHeightValue(sizePositionPaneModel.getTitleHeight());
         }
      }
      else if(followsDensity) {
         info.setUserTitleHeight(false);
         info.setTitleHeightValue(info.getLegacyTitleHeight());
      }
      else {
         info.setUserTitleHeight(true);
         info.setTitleHeightValue(sizePositionPaneModel.getTitleHeight());
      }

      info.setEnabledValue(generalPropPaneModel.getEnabled());

      info.setPrimary(basicGeneralPaneModel.isPrimary());
      info.setVisibleValue(basicGeneralPaneModel.getVisible());

      OutputColumnRefModel selectedColumn = calendarDataPaneModel.getSelectedColumn();

      if(selectedColumn == null) {
         info.setDataRef(null);
      }
      else {
         String firstTable = VSUtil.getTableName(calendarDataPaneModel.getSelectedTable());
         List<String> additionalNames =
            calendarDataPaneModel.getAdditionalTables().stream()
               .map(VSUtil::getTableName)
               .collect(Collectors.toList());
         // a cube table is resolved from its data source without a permission check, so
         // check a newly bound one before it is set (Bug #77427)
         queryManagerService.checkNewCubeTablesReadPermission(
            firstTable, additionalNames, info.getTableNames(), principal);
         info.setFirstTableName(firstTable);
         info.setAdditionalTableNames(additionalNames);
         AttributeRef aRef = new AttributeRef(selectedColumn.getEntity(),
                                              selectedColumn.getAttribute());
         aRef.setRefType(selectedColumn.getRefType());
         ColumnRef cRef = new ColumnRef(aRef);
         cRef.setDataType(selectedColumn.getDataType());
         info.setDataRef(cRef);
      }

      int oMode = info.getViewModeValue();
      int oldType = info.getShowTypeValue();

      if(kindGiven) {
         info.setDateControlValue(newKind);
      }

      int type = calendarAdvancedPaneModel.getShowType();
      int mode = calendarAdvancedPaneModel.getViewMode();
      info.setShowTypeValue(type);
      info.setViewModeValue(mode);

      // adjust position for bottom-tabs container when show type or height changes
      Viewsheet vs = viewsheet.getViewsheet();
      CalendarVSAssembly calAssembly =
         (CalendarVSAssembly) vs.getAssembly(objectId);

      if(calAssembly != null &&
         calAssembly.getContainer() instanceof TabVSAssembly tabContainer)
      {
         TabVSAssemblyInfo tabInfo =
            (TabVSAssemblyInfo) tabContainer.getVSAssemblyInfo();

         if(tabInfo.getBottomTabsValue() && tabInfo.getPixelOffset() != null
            && info.getPixelOffset() != null)
         {
            int tabTop = tabInfo.getPixelOffset().y;
            int x = info.getPixelOffset().x;

            if(info.rendersAsDateField()) {
               // a Date field stands on the strip with its closed field height (Bug #85437)
               info.setPixelOffset(new Point(x, tabTop - VSDensityDefaults.dateFieldHeight(info)));
            }
            else if(type == CalendarVSAssemblyInfo.DROPDOWN_SHOW_TYPE) {
               info.setPixelOffset(new Point(x, tabTop - info.getTitleHeight()));
            }
            else {
               Dimension size = info.getPixelSize();

               // only apply the default calendar height when switching from dropdown, keep
               // the current (user) height otherwise. set the size directly instead of
               // setShowType() + fixCalendarSize(), which would leak the runtime show type
               // flag into the assembly and reset later resizes on writeXML
               if(oldType != type || size == null) {
                  size = new Dimension(size != null ? size.width : 3 * 70,
                                       CalendarVSAssemblyInfo.DEFAULT_CALENDAR_HEIGHT);
                  info.setPixelSize(size);
               }

               // the title is drawn inside the calendar height, grow the calendar
               // when the title leaves no room for the body so it does not render
               // past its height and cover the tabs
               int fitHeight = info.fitCalendarHeightToTitle(size.height);

               if(fitHeight != size.height) {
                  size = new Dimension(size.width, fitHeight);
                  info.setPixelSize(size);
               }

               info.setPixelOffset(new Point(x, tabTop - size.height));
            }
         }
      }

      info.setYearViewValue(calendarAdvancedPaneModel.isYearView());
      info.setDaySelectionValue(calendarAdvancedPaneModel.isDaySelection());
      info.setSingleSelectionValue(calendarAdvancedPaneModel.isSingleSelection());
      info.setSubmitOnChangeValue(calendarAdvancedPaneModel.isSubmitOnChange());
      String minValue = boundValue(calendarAdvancedPaneModel.getMin());
      String maxValue = boundValue(calendarAdvancedPaneModel.getMax());
      requireValidBounds(minValue, maxValue, info.getMinValue(), info.getMaxValue());
      info.setMinValue(minValue);
      info.setMaxValue(maxValue);

      //If switched from double to single calendar, reset dates (and the quick range token)
      if(oMode != mode) {
         info.setDates(new String[0]);
      }

      if(kindGiven) {
         saveDateField(info, calendarAdvancedPaneModel, keptSize);
      }

      // switching Control to Classic on a double calendar leaves the Date field's value behind
      if(mode == CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE && !info.isDateField()) {
         info.setSubmitOnChangeValue(false);
      }

      info.setScriptEnabled(vsAssemblyScriptPaneModel.scriptEnabled());
      info.setScript(vsAssemblyScriptPaneModel.expression());

      this.vsObjectPropertyService.editObjectProperty(
         viewsheet, info, objectId, basicGeneralPaneModel.getName(), linkUri,
         principal, commandDispatcher, true, value.getRevision());

      return null;
   }


   /**
    * Store the Date field settings of the dialog (Bug #85437, Bug #85489): the fiscal year
    * start and the designer entries, the quick ranges that are on (a list of just the eight
    * original ones is stored as absent, so a calendar that was not edited writes nothing
    * new), the Default quick range (token plus the dates it resolves to; none, or a
    * built-in that is switched off or not usable in this mode, clears the token and the
    * calendar starts empty) and the minimum height of a Date field.
    */
   private void saveDateField(CalendarVSAssemblyInfo info, CalendarAdvancedPaneModel model,
                              Dimension oldSize)
   {
      // first: the Default quick range below resolves with them
      if(info.isDateField()) {
         Integer month = model.getFiscalYearStartMonth();
         Integer day = model.getFiscalYearStartDay();

         if(month != null || day != null) {
            info.setFiscalYearStartValue(
               month != null ? month : info.getFiscalYearStartMonthValue(),
               day != null ? day : info.getFiscalYearStartDayValue());
         }

         if(model.getQuickRangeEntries() != null) {
            info.setQuickRangeEntriesValue(CalendarQuickRangeEntry.usable(
               model.getQuickRangeEntries().stream()
                  .map(CalendarQuickRangeEntry::fromMap).collect(Collectors.toList()),
               label -> Catalog.getCatalog().getString(label)));
         }
      }

      List<String> builtIns = model.getQuickRangeBuiltIns();

      if(builtIns != null) {
         List<String> ordered = CalendarQuickRange.BUILT_INS.stream()
            .filter(builtIns::contains).collect(Collectors.toList());
         info.setQuickRangeBuiltInsValue(
            ordered.equals(CalendarQuickRange.LEGACY_BUILT_INS) ? null : ordered);
      }

      String oldToken = info.getQuickRangeToken();
      String token = model.getDefaultQuickRange();
      token = token == null || token.isBlank() ? null : token.trim();

      if(token != null && info.isDateField()) {
         if(info.setQuickRange(token, CalendarQuickRange.current())) {
            // copying this info into the assembly must not clear it for a Mode change saved in
            // the same Apply
            info.setSelectionForNewMode(true);
         }
         // a designer entry that is only reversed today is ignored for that day, it stays the
         // Default quick range (Bug #85489)
         else if(info.isDateRange() && info.isQuickRangesOn() &&
            info.getQuickRangeEntry(token) != null)
         {
            if(!token.equals(oldToken)) {
               info.setDates(new String[0]);
               info.setQuickRangeToken(token);
            }

            info.setSelectionForNewMode(true);
         }
         else {
            info.setDates(new String[0]);
         }
      }
      else if(oldToken != null) {
         // none, or Single date / Classic: the stored token and its dates go
         info.setDates(new String[0]);
      }

      // the object height of a Date field is at least the closed field height; a stored height
      // that is smaller is not changed unless the dialog itself changes the height
      Dimension size = info.getPixelSize();

      if(info.isDateField() && size != null) {
         int min = VSDensityDefaults.dateFieldHeight(info);

         if(size.height < min && (oldSize == null || oldSize.height != size.height)) {
            info.setPixelSize(new Dimension(size.width, min));
         }
      }
   }

   private static String boundValue(DynamicValueModel bound) {
      String value = bound == null ? null : bound.convertToValue();
      return value == null || value.isBlank() ? null : value;
   }

   private static boolean isStaticBound(String value) {
      return value != null && !VSUtil.isVariableValue(value) && !VSUtil.isScriptValue(value);
   }

   private static LocalDate parseBound(String name, String value) {
      Matcher matcher = DATE_PATTERN.matcher(value);

      if(matcher.matches()) {
         try {
            return LocalDate.of(Integer.parseInt(matcher.group(1)),
                                Integer.parseInt(matcher.group(2)),
                                Integer.parseInt(matcher.group(3)));
         }
         catch(DateTimeException e) {
            // not a real calendar day, refused below
         }
      }

      throw new IllegalArgumentException(
         "Calendar '" + name + "' (" + value + ") is not a valid date; use yyyy-MM-dd, " +
         "e.g. 2022-05-12");
   }

   /**
    * Refuses a static min/max that is not a real yyyy-MM-dd date (the runtime silently drops
    * such a bound), and a static min that is not strictly before a static max (mirrors
    * {@code calendar-advanced-pane.component.ts}'s {@code minGreaterThanMaxValidator}).
    * Variables, expressions and empty values are not checked. A bound equal to the value
    * already stored is not re-validated, so an unrelated read-modify-write edit of a calendar
    * that already holds a legacy bad bound is not blocked.
    */
   private void requireValidBounds(String min, String max, String oldMin, String oldMax) {
      boolean minChanged = !Objects.equals(min, boundValue(oldMin));
      boolean maxChanged = !Objects.equals(max, boundValue(oldMax));
      LocalDate minDate = null;
      LocalDate maxDate = null;

      if(isStaticBound(min) && minChanged) {
         minDate = parseBound("min", min);
      }

      if(isStaticBound(max) && maxChanged) {
         maxDate = parseBound("max", max);
      }

      if((minChanged || maxChanged) && isStaticBound(min) && isStaticBound(max)) {
         try {
            minDate = minDate != null ? minDate : parseBound("min", min);
            maxDate = maxDate != null ? maxDate : parseBound("max", max);
         }
         catch(IllegalArgumentException e) {
            // the unchanged side is a legacy bad value; nothing to order against
            return;
         }

         if(!minDate.isBefore(maxDate)) {
            throw new IllegalArgumentException(
               "Calendar 'min' (" + min + ") must be before 'max' (" + max + "). " +
               "The Composer UI refuses this the same way: a calendar cannot show a range that " +
               "starts on or after its own end.");
         }
      }
   }

   private static String boundValue(String value) {
      return value == null || value.isBlank() ? null : value;
   }

   private static final Pattern DATE_PATTERN =
      Pattern.compile("^(\\d{4})-(0?[1-9]|1[0-2])-(0?[1-9]|[12]\\d|3[01])$");

   private final VSObjectPropertyService vsObjectPropertyService;
   private final VSOutputService vsOutputService;
   private final VSDialogService dialogService;
   private final ViewsheetService viewsheetService;
   private final VSTrapService trapService;
   private final VSAssemblyInfoHandler assemblyInfoHandler;
   private final QueryManagerService queryManagerService;
}
