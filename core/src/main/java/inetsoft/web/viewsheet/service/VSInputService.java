/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.web.viewsheet.service;


import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.analytic.composition.event.InputScriptEvent;
import inetsoft.analytic.composition.event.VSEventUtil;
import inetsoft.cluster.*;
import inetsoft.report.*;
import inetsoft.report.composition.*;
import inetsoft.report.composition.execution.*;
import inetsoft.report.internal.table.*;
import inetsoft.report.script.viewsheet.*;
import inetsoft.sree.security.ResourceAction;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.table.XSwappableTable;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.*;
import inetsoft.util.script.ScriptException;
import inetsoft.web.binding.event.VSOnClickEvent;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.binding.handler.VSColumnHandler;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import inetsoft.web.composer.model.TreeNodeModel;
import inetsoft.web.composer.model.vs.*;
import inetsoft.web.composer.vs.dialog.DataInputController;
import inetsoft.web.composer.vs.objects.controller.*;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.command.MessageCommand;
import inetsoft.web.viewsheet.event.*;
import inetsoft.web.vswizard.model.VSWizardConstants;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.awt.*;
import java.math.BigDecimal;
import java.security.Principal;
import java.text.Format;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.regex.Pattern;

@Service
@ClusterProxy
public class VSInputService {

   public VSInputService(VSObjectService vsObjectService,
                         CoreLifecycleService coreLifecycleService,
                         ViewsheetService viewsheetService,
                         VSObjectPropertyService vsObjectPropertyService,
                         VSDialogService dialogService,
                         VSTrapService trapService,
                         DataRefModelFactoryService dataRefModelFactoryService,
                         VSAssemblyInfoHandler vsAssemblyInfoHandler,
                         VSColumnHandler vsColumnHandler,
                         QueryManagerService queryManagerService)
   {
      this.vsObjectService = vsObjectService;
      this.coreLifecycleService = coreLifecycleService;
      this.viewsheetService = viewsheetService;
      this.vsObjectPropertyService = vsObjectPropertyService;
      this.dialogService = dialogService;
      this.trapService = trapService;
      this.dataRefModelFactoryService = dataRefModelFactoryService;
      this.vsAssemblyInfoHandler = vsAssemblyInfoHandler;
      this.vsColumnHandler = vsColumnHandler;
      this.queryManagerService = queryManagerService;
   }

   /**
    * Apply selection.
    *
    * @param assemblyName   the name of the selection assembly
    * @param selectedObject the selected object
    * @param principal      a principal identifying the current user.
    * @param dispatcher     the command dispatcher.
    * @param linkUri        the link URI
    *
    * @throws Exception if the selection could not be applied.
    */
   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void singleApplySelection(@ClusterProxyKey String vsId, String assemblyName, Object selectedObject,
                                    Principal principal, CommandDispatcher dispatcher,
                                    @LinkUri String linkUri) throws Exception
   {
      final int hint = this.applySelection(vsId, assemblyName, selectedObject, principal, dispatcher);
      refreshVS(vsId, principal, dispatcher, getOldCrosstabInfo(vsId, principal),
                new String[]{ assemblyName }, new Object[]{ selectedObject }, new int[]{ hint },
                linkUri);
      // keep the 'event' object until onLoad is called. (62609)
      detachScriptEvent(vsId, principal);

      return null;
   }

   private void detachScriptEvent(String vsId, Principal principal) throws Exception {
      RuntimeViewsheet rvs =
         vsObjectService.getRuntimeViewsheet(vsId, principal);
      rvs.getViewsheetSandbox().ifPresent(ViewsheetSandbox::detachScriptEvent);
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void multiApplySelection(@ClusterProxyKey String vsId, String[] assemblyNames, Object[] selectedObjects, Principal principal,
                                   CommandDispatcher dispatcher, @LinkUri String linkUri)
      throws Exception
   {
      int[] hints = new int[assemblyNames.length];
      Map<String, VSAssemblyInfo> oldCrosstabInfo = getOldCrosstabInfo(vsId, principal);

      for(int i = 0; i < assemblyNames.length; i++) {
         hints[i] = applySelection(vsId, assemblyNames[i], selectedObjects[i],
                                   principal, dispatcher);
      }

      refreshVS(vsId, principal, dispatcher, oldCrosstabInfo, assemblyNames,
                selectedObjects, hints, linkUri);
      // keep the 'event' object until onLoad is called. (62609)
      detachScriptEvent(vsId, principal);

      return null;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void applySelection(@ClusterProxyKey String vsId, VSListInputSelectionEvent event,
                              Principal principal, CommandDispatcher dispatcher,
                              @LinkUri String linkUri)
      throws Exception
   {
      final String assemblyName = event.assemblyName();
      final RuntimeViewsheet rvs = vsObjectService.getRuntimeViewsheet(vsId, principal);
      final Viewsheet viewsheet = rvs.getViewsheet();
      final ComboBoxVSAssembly assembly = (ComboBoxVSAssembly) viewsheet.getAssembly(assemblyName);
      final ComboBoxVSAssemblyInfo info = (ComboBoxVSAssemblyInfo) assembly.getVSAssemblyInfo();
      Object selectedValue = event.value();

      try {
         // a date is sent as a wall clock date string instead of an instant, and is
         // converted in applySelection0() so that the submit button path gets it too
         if(info.isCalendar() && isWallClockDate(info.getDataType(), selectedValue)) {
            // not an instant, leave it alone
         }
         else if(info.isCalendar() && selectedValue != null && !"".equals(selectedValue)) {
            try {
               selectedValue = new Date(Long.parseLong(selectedValue.toString()));
            }
            catch(Exception ex) {
               String fmt = info.getFormat().getFormat();
               String spec = info.getFormat().getFormatExtent();
               Format format = TableFormat.getFormat(fmt, spec);

               if(format != null) {
                  selectedValue = format.parseObject(selectedValue.toString());
               }
               else {
                  throw ex;
               }
            }
         }
      }
      catch(Exception e) {
         MessageCommand command = new MessageCommand();
         command.setMessage(e.getMessage());
         command.setType(MessageCommand.Type.ERROR);
         dispatcher.sendCommand(command);
         return null;
      }

      singleApplySelection(vsId, assemblyName, selectedValue, principal, dispatcher, linkUri);

      return null;
   }

   /**
    * Check if the value is a wall clock date (yyyy-MM-dd), which is how the client sends the
    * value of a date combobox. Such a value carries no time of day and no time zone, so it
    * must not be treated as an instant.
    */
   private static boolean isWallClockDate(String dataType, Object value) {
      return XSchema.DATE.equals(dataType) && value instanceof String &&
         WALL_CLOCK_DATE.matcher((String) value).matches();
   }

   /**
    * Convert a wall clock date string into the date it names, keeping the day exactly as
    * picked. Both of the alternatives shift the day for a date inside a zone's Local Mean
    * Time era: the browser resolves a zone offset through ICU, which models LMT, while
    * java.util.Date reports a whole hour offset for the same instant, and CoreTool.parseDate
    * splits the difference by parsing with LMT and truncating without it.
    *
    * @return the converted value, or the value unchanged if it is not a wall clock date.
    */
   private static Object convertWallClockDate(String dataType, Object value) {
      if(!isWallClockDate(dataType, value)) {
         return value;
      }

      try {
         return java.sql.Date.valueOf(LocalDate.parse(value.toString()));
      }
      catch(Exception ex) {
         LOG.debug("Not a valid date: {}", value, ex);
         return value;
      }
   }

   /**
    * Computes the grid point {@code min + n * increment} nearest to {@code value}. The product
    * and sum are done in decimal (via the shortest decimal form of each double) so an inexact
    * binary increment such as 0.05 or 0.1 does not leave noise like 0.15000000000000002; the
    * noise grows with the number of steps and with a non-zero min.
    */
   private static double snapToGrid(double value, double min, double increment) {
      long steps = Math.round((value - min) / increment);

      return BigDecimal.valueOf(steps).multiply(BigDecimal.valueOf(increment))
         .add(BigDecimal.valueOf(min)).doubleValue();
   }

   /**
    * Rounds a slider's incoming value onto its increment grid when "Snap to Increment" is on.
    *
    * <p>Snapping used to live only in the browser — {@code vs-slider.component.ts}'s own
    * {@code snap()} rounds the drag handle's position before {@code applySelection()} ever sends
    * a value, and nothing on this side looked at {@code isSnap()} or {@code getIncrement()}
    * again. {@code NumericRangeVSAssemblyInfo.setSelectedObject} clamps to min/max and stores
    * whatever else it is given, so every non-browser caller — this service's own programmatic endpoint,
    * a script, any future API client — stored an off-grid value that the handle could never have
    * produced. Doing it here rather than in {@code setSelectedObject} keeps range slider and time
    * slider, which share that setter and have no snap concept, untouched.
    *
    * <p>The formula is deliberately the same one the component uses, measured from {@code min}
    * rather than from zero, so both callers land on the same grid. The min/max clamp still runs
    * afterwards in {@code setSelectedObject}.
    *
    * @return the snapped value, or the value unchanged when snap is off, the increment is
    *         unusable, or the value is not a number.
    */
   // package-private for VSInputServiceSnapTest
   static Object snapToIncrement(SliderVSAssemblyInfo info, Object obj) {
      if(!(obj instanceof Number num) || !info.isSnap()) {
         return obj;
      }

      double increment = info.getIncrement();

      if(!(increment > 0) || Double.isInfinite(increment)) {
         return obj;
      }

      double value = num.doubleValue();
      double min = info.getMin();
      double snapped = snapToGrid(value, min, increment);

      if(snapped == value) {
         return obj;
      }

      // Keep the caller's own numeric class: the value was produced by Tool.getData() for the
      // assembly's data type, and handing back a Double for an integer slider would change the
      // type that gets stored and written back.
      if(obj instanceof Integer) {
         return (int) Math.round(snapped);
      }
      else if(obj instanceof Long) {
         return Math.round(snapped);
      }
      else if(obj instanceof Short) {
         return (short) Math.round(snapped);
      }
      else if(obj instanceof Byte) {
         return (byte) Math.round(snapped);
      }
      else if(obj instanceof Float) {
         return (float) snapped;
      }
      else if(obj instanceof BigDecimal) {
         return BigDecimal.valueOf(snapped);
      }

      return snapped;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public String setDetailHeight(@ClusterProxyKey String runtimeId, String objectId,
                                 double height, Principal principal) throws Exception
   {
      RuntimeViewsheet rvs;
      Viewsheet vs;
      VSAssembly assembly;
      ListInputVSAssemblyInfo assemblyInfo;

      try {
         rvs = viewsheetService.getViewsheet(runtimeId, principal);
         vs = rvs.getViewsheet();
         assembly = vs.getAssembly(objectId);
         assemblyInfo = (ListInputVSAssemblyInfo) assembly.getVSAssemblyInfo();
         assemblyInfo.setCellHeight((int) height);
         assemblyInfo.setUserCellHeight(true);
      }
      catch(Exception e) {
         throw e;
      }

      return null;
   }


   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void onConfirm(@ClusterProxyKey String vsId, String name, String x, String y, boolean isConfirm,
                         VSOnClickEvent confirmEvent, String linkUri, Principal principal, CommandDispatcher dispatcher) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(vsId, principal);
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty()) {
         return null;
      }

      ViewsheetScope scope = box.get().getScope();
      List<UserMessage> usrmsg = new ArrayList<>();

      //Bug #21607 on confirm event, first execute script to get the correct message
      if(confirmEvent.confirmed()) {
         try {
            scope.execute("confirmEvent.confirmed = true", ViewsheetScope.VIEWSHEET_SCRIPTABLE);
         }
         catch(Exception ignore) {
         }

         onClick(vsId, name, x, y, linkUri, isConfirm, usrmsg, principal, dispatcher);
      }

      //set confirmEvent.confirmed back to false
      if(isConfirm) {
         try {
            scope.execute("confirmEvent.confirmed = false", ViewsheetScope.VIEWSHEET_SCRIPTABLE);
         }
         catch(Exception e) {
         }
      }

      //pop up confirm dialog
      String cmsg = Tool.getConfirmMessage();
      Tool.clearConfirmMessage();

      if(cmsg != null) {
         MessageCommand cmd = new MessageCommand();
         cmd.setMessage(cmsg);
         cmd.setType(MessageCommand.Type.CONFIRM);
         VSOnClickEvent event = new VSOnClickEvent();
         event.setConfirmEvent(true);
         cmd.addEvent("/events/onclick/" + name + "/" + x +
                         "/" + y + "/" + true, event);
         dispatcher.sendCommand(cmd);
      }

      if(!usrmsg.isEmpty()) {
         final UserMessage userMessage = usrmsg.get(0);

         if(userMessage != null) {
            dispatcher.sendCommand(MessageCommand.fromUserMessage(userMessage));
         }
      }

      return null;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void onClick(@ClusterProxyKey String vsId, String name, String x, String y, VSSubmitEvent submitEvent,
                       String linkUri, Principal principal, CommandDispatcher dispatcher) throws Exception
   {
      ChangedAssemblyList submitList = null;

      if(submitEvent != null && submitEvent.values() != null) {
         final InputValue[] inputValues = submitEvent.values();

         if(inputValues != null) {
            final String[] assemblyNames = Arrays.stream(inputValues)
               .map(InputValue::assemblyName)
               .toArray(String[]::new);
            final Object[] selectedObjects = Arrays.stream(inputValues)
               .map(InputValue::value)
               .toArray();
            multiApplySelection(vsId, assemblyNames,
                                                       selectedObjects, principal, dispatcher, linkUri);

            // Commit the submitted values into their bound embedded tables now, before the
            // "refresh viewsheet after submit" button option (SubmitVSAssemblyInfo default)
            // does a full viewsheet reset. That reset re-derives each input's selected value
            // from its bound table cell, which would otherwise clobber the value just applied
            // above with the stale, pre-submit value before it ever gets written back.
            // The returned list holds what onLoad changed in response to the submitted
            // values. A later processChange only sees changes made after this one, so the
            // submit must execute this list or those changes never reach the client
            // (Bug #78878).
            submitList = commitInputTableWrites(vsId, assemblyNames, principal, dispatcher,
                                                linkUri);
         }
      }

      onClick(vsId, name, x, y, linkUri, false, null, principal, dispatcher, submitList);

      return null;
   }

   /**
    * Write the current (just-applied) selected values of the given input assemblies into
    * their bound embedded table cells, if any.
    *
    * @return the changed assembly list the changes were processed into, or {@code null} if
    *         the viewsheet has no sandbox.
    */
   private ChangedAssemblyList commitInputTableWrites(String vsId, String[] assemblyNames,
                                                      Principal principal,
                                                      CommandDispatcher dispatcher,
                                                      String linkUri)
      throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(vsId, principal);
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty()) {
         return null;
      }

      ChangedAssemblyList clist =
         coreLifecycleService.createList(true, dispatcher, rvs, linkUri);

      box.get().lockWrite();

      try {
         for(String assemblyName : assemblyNames) {
            box.get().processChange(assemblyName, VSAssembly.OUTPUT_DATA_CHANGED, clist);
         }
      }
      finally {
         box.get().unlockWrite();
      }

      return clist;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public CheckboxPropertyDialogModel getCheckBoxPropertyModel(@ClusterProxyKey String runtimeId,
                                                               String objectId, Principal principal) throws Exception
   {
      RuntimeViewsheet rvs;
      Viewsheet vs;
      CheckBoxVSAssembly checkBoxAssembly;
      CheckBoxVSAssemblyInfo checkBoxAssemblyInfo;

      try {
         rvs = viewsheetService.getViewsheet(runtimeId, principal);
         vs = rvs.getViewsheet();
         checkBoxAssembly = (CheckBoxVSAssembly) vs.getAssembly(objectId);
         checkBoxAssemblyInfo = (CheckBoxVSAssemblyInfo) checkBoxAssembly.getVSAssemblyInfo();
      }
      catch(Exception e) {
         throw e;
      }

      CheckboxPropertyDialogModel result = new CheckboxPropertyDialogModel();
      CheckboxGeneralPaneModel checkBoxGeneralPaneModel =
         result.getCheckboxGeneralPaneModel();
      TitlePropPaneModel titlePropPaneModel =
         checkBoxGeneralPaneModel.getTitlePropPaneModel();
      GeneralPropPaneModel generalPropPaneModel =
         checkBoxGeneralPaneModel.getGeneralPropPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel =
         generalPropPaneModel.getBasicGeneralPaneModel();
      ListValuesPaneModel listValuesPaneModel =
         checkBoxGeneralPaneModel.getListValuesPaneModel();
      SizePositionPaneModel sizePositionPaneModel =
         checkBoxGeneralPaneModel.getSizePositionPaneModel();
      ComboBoxEditorModel checkBoxEditorModel =
         listValuesPaneModel.getComboBoxEditorModel();
      SelectionListDialogModel selectionListDialogModel =
         checkBoxEditorModel.getSelectionListDialogModel();
      SelectionListEditorModel selectionListEditorModel =
         selectionListDialogModel.getSelectionListEditorModel();
      VariableListDialogModel variableListDialogModel =
         checkBoxEditorModel.getVariableListDialogModel();
      DataInputPaneModel dataInputPaneModel = result.getDataInputPaneModel();
      VSAssemblyScriptPaneModel.Builder vsAssemblyScriptPaneModel =
         VSAssemblyScriptPaneModel.builder();

      titlePropPaneModel.setVisible(checkBoxAssemblyInfo.getTitleVisibleValue());
      titlePropPaneModel.setTitle(checkBoxAssemblyInfo.getTitleValue());

      generalPropPaneModel.setShowEnabledGroup(true);
      generalPropPaneModel.setEnabled(checkBoxAssemblyInfo.getEnabledValue());
      generalPropPaneModel.setShowSubmitCheckbox(true);
      generalPropPaneModel.setSubmitOnChange(
         Boolean.valueOf(checkBoxAssemblyInfo.getSubmitOnChangeValue()));

      basicGeneralPaneModel.setName(checkBoxAssemblyInfo.getAbsoluteName());
      basicGeneralPaneModel.setPrimary(checkBoxAssemblyInfo.isPrimary());
      basicGeneralPaneModel.setVisible(checkBoxAssemblyInfo.getVisibleValue());
      basicGeneralPaneModel.setObjectNames(this.vsObjectPropertyService.getObjectNames(
         vs, checkBoxAssemblyInfo.getAbsoluteName()));
      basicGeneralPaneModel.setRefresh(checkBoxAssemblyInfo.isRefresh());

      listValuesPaneModel.setSortType(checkBoxAssemblyInfo.getSortTypeValue());
      listValuesPaneModel.setEmbeddedDataDown(
         checkBoxAssemblyInfo.isEmbeddedDataDownValue());
      listValuesPaneModel.setSelectFirstItem(checkBoxAssemblyInfo.getSelectFirstItemValue());

      Point pos = dialogService.getAssemblyPosition(checkBoxAssemblyInfo, vs);
      Dimension size = dialogService.getAssemblySize(checkBoxAssemblyInfo, vs);

      sizePositionPaneModel.setPositions(pos, size);
      VSDialogService.readOptionHeights(checkBoxAssemblyInfo, sizePositionPaneModel);
      VSDialogService.readSizeFollowsDensity(checkBoxAssemblyInfo, sizePositionPaneModel, true);
      sizePositionPaneModel.setContainer(checkBoxAssembly.getContainer() != null);

      ListData listData = checkBoxAssemblyInfo.getListData() == null ?
         new ListData() : checkBoxAssemblyInfo.getListData();
      checkBoxEditorModel.setDataType(checkBoxAssemblyInfo.getEmbeddedDataType());

      switch(checkBoxAssemblyInfo.getSourceType()) {
      case ListInputVSAssembly.EMBEDDED_SOURCE:
         checkBoxEditorModel.setEmbedded(true);
         break;
      case ListInputVSAssembly.BOUND_SOURCE:
         checkBoxEditorModel.setQuery(true);
         break;
      case ListInputVSAssembly.MERGE_SOURCE:
         checkBoxEditorModel.setEmbedded(true);
         checkBoxEditorModel.setQuery(true);
         break;
      }

      // keep consistent of the data type
      if(!listData.getDataType().equals(checkBoxAssemblyInfo.getEmbeddedDataType())) {
         listData.setDataType(checkBoxAssemblyInfo.getEmbeddedDataType());
      }

      List<String> values = new ArrayList<>();
      String dtype = listData.getDataType();

      for(Object val : listData.getValues()) {
         String valueString = val == null ? null : Tool.getDataString(val, dtype);
         values.add(valueString);
      }

      variableListDialogModel.setDataType(dtype);
      variableListDialogModel.setLabels(listData.getLabels());
      variableListDialogModel.setValues(values.toArray(new String[0]));

      ListBindingInfo listBindingInfo = checkBoxAssemblyInfo.getListBindingInfo();
      List<String[]> tablesList = this.getInputTablesArray(rvs, principal);
      selectionListEditorModel.setTables(tablesList.get(0));
      selectionListEditorModel.setLocalizedTables(tablesList.get(1));
      selectionListEditorModel.setLTablesDescription(tablesList.get(2));
      selectionListEditorModel.setForm(checkBoxAssemblyInfo.isForm());

      if(listBindingInfo != null) {
         selectionListEditorModel.setTable(listBindingInfo.getTableName());
         selectionListEditorModel.setColumn(
            listBindingInfo.getLabelColumn() == null ?
               "" : listBindingInfo.getLabelColumn().getName());
         selectionListEditorModel.setValue(
            listBindingInfo.getValueColumn() == null ?
               "" : listBindingInfo.getValueColumn().getName());
         selectionListEditorModel.setDataType(
            listBindingInfo.getDataType());
      }

      getTableName(checkBoxAssemblyInfo, dataInputPaneModel);
      dataInputPaneModel.setTargetTree(getInputTablesTree(rvs, true, principal));

      vsAssemblyScriptPaneModel.scriptEnabled(checkBoxAssemblyInfo.isScriptEnabled());
      vsAssemblyScriptPaneModel.expression(checkBoxAssemblyInfo.getScript() == null ?
                                              "" : checkBoxAssemblyInfo.getScript());
      result.setVsAssemblyScriptPaneModel(vsAssemblyScriptPaneModel.build());

      return result;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void setCheckboxPropertyModel(@ClusterProxyKey String vsId, String objectId,
                                        CheckboxPropertyDialogModel value,String linkUri,
                                        Principal principal, CommandDispatcher commandDispatcher)
      throws Exception
   {
      RuntimeViewsheet viewsheet;
      CheckBoxVSAssemblyInfo checkBoxAssemblyInfo;

      try {
         ViewsheetService engine = viewsheetService;
         viewsheet = engine.getViewsheet(vsId, principal);
         CheckBoxVSAssembly checkBoxAssembly = (CheckBoxVSAssembly)
            viewsheet.getViewsheet().getAssembly(objectId);
         checkBoxAssemblyInfo = (CheckBoxVSAssemblyInfo)
            Tool.clone(checkBoxAssembly.getVSAssemblyInfo());
      }
      catch(Exception e) {
         throw e;
      }

      CheckboxGeneralPaneModel checkBoxGeneralPaneModel = value.getCheckboxGeneralPaneModel();
      TitlePropPaneModel titlePropPaneModel = checkBoxGeneralPaneModel.getTitlePropPaneModel();
      GeneralPropPaneModel generalPropPaneModel =
         checkBoxGeneralPaneModel.getGeneralPropPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel = generalPropPaneModel.getBasicGeneralPaneModel();
      SizePositionPaneModel sizePositionPaneModel =
         checkBoxGeneralPaneModel.getSizePositionPaneModel();
      DataInputPaneModel dataInputPaneModel = value.getDataInputPaneModel();
      VSAssemblyScriptPaneModel vsAssemblyScriptPaneModel = value.getVsAssemblyScriptPaneModel();

      checkBoxAssemblyInfo.setTitleVisibleValue(titlePropPaneModel.isVisible());
      checkBoxAssemblyInfo.setTitleValue(titlePropPaneModel.getTitle());

      checkBoxAssemblyInfo.setEnabledValue(generalPropPaneModel.getEnabled());
      checkBoxAssemblyInfo.setSubmitOnChangeValue(generalPropPaneModel.isSubmitOnChange() + "");

      checkBoxAssemblyInfo.setPrimary(basicGeneralPaneModel.isPrimary());
      checkBoxAssemblyInfo.setVisibleValue(basicGeneralPaneModel.getVisible());
      checkBoxAssemblyInfo.setRefreshValue(basicGeneralPaneModel.isRefresh() + "");

      dialogService.applyOptionListSize(
         checkBoxAssemblyInfo, sizePositionPaneModel, viewsheet.getViewsheet());
      dialogService.setAssemblyPosition(checkBoxAssemblyInfo, sizePositionPaneModel);

      setListValues(checkBoxAssemblyInfo, value, viewsheet, principal);

      // TODO validate column/row variable/expression type
      String table = resolveInputTableBinding(viewsheet.getViewsheet().getBaseWorksheet(),
         viewsheet.getViewsheet(), dataInputPaneModel.getTable(),
         dataInputPaneModel.getColumnValue());
      checkBoxAssemblyInfo.setTableName(table == null ? "" : table);
      checkBoxAssemblyInfo.setVariable(resolvesToVariableBinding(
         viewsheet.getViewsheet().getBaseWorksheet(), viewsheet.getViewsheet(), table,
         dataInputPaneModel.getColumnValue()));

      checkBoxAssemblyInfo.setScriptEnabled(vsAssemblyScriptPaneModel.scriptEnabled());
      checkBoxAssemblyInfo.setScript(vsAssemblyScriptPaneModel.expression());

      this.vsObjectPropertyService.editObjectProperty(
         viewsheet, checkBoxAssemblyInfo, objectId, basicGeneralPaneModel.getName(),
         linkUri, principal, commandDispatcher);

      return null;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public VSTableTrapModel checkTrap(@ClusterProxyKey String runtimeId, CheckboxPropertyDialogModel model,
                                     String objectId, Principal principal) throws Exception
   {
      RuntimeViewsheet viewsheet = viewsheetService.getViewsheet(runtimeId, principal);
      CheckBoxVSAssembly checkBoxVSAssembly =
         (CheckBoxVSAssembly) viewsheet.getViewsheet().getAssembly(objectId);

      if(checkBoxVSAssembly == null) {
         return VSTableTrapModel.builder()
            .showTrap(false)
            .build();
      }

      VSAssemblyInfo oldAssemblyInfo =
         (VSAssemblyInfo) Tool.clone(checkBoxVSAssembly.getVSAssemblyInfo());
      CheckBoxVSAssemblyInfo newAssemblyInfo =
         (CheckBoxVSAssemblyInfo) Tool.clone(checkBoxVSAssembly.getVSAssemblyInfo());

      setListValues(newAssemblyInfo, model, viewsheet, principal);

      return trapService.checkTrap(viewsheet, oldAssemblyInfo, newAssemblyInfo);
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public VSSortingDialogModel getVSSortingDialogModel(@ClusterProxyKey String runtimeId, String objectId,
                                                       Principal principal) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      Viewsheet viewsheet = rvs.getViewsheet();
      CalcTableVSAssembly assembly = (CalcTableVSAssembly) viewsheet.getAssembly(objectId);
      CalcTableVSAssemblyInfo assemblyInfo = (CalcTableVSAssemblyInfo) assembly.getVSAssemblyInfo();
      SourceInfo sourceInfo = assemblyInfo.getSourceInfo();
      SortInfo sortInfo = assemblyInfo.getSortInfo();
      ColumnSelection columnSelection = null;
      SortRef[] sortRefs = sortInfo == null ? new SortRef[0] : sortInfo.getSorts();
      List<VSSortRefModel> columnSortList = new ArrayList<>();
      List<VSSortRefModel> columnNoneList = new ArrayList<>();
      DataRef[] allColumns = new DataRef[0];

      if(sourceInfo != null && sourceInfo.getSource() != null) {
         columnSelection = vsColumnHandler.getTableColumns(rvs, sourceInfo.getSource(), null,
                                                           null, null, false,
                                                           false, true, false,
                                                           false, true, principal);
         allColumns = (DataRef[]) Collections.list(columnSelection.getAttributes()).toArray(new DataRef[0]);
      }

      if(columnSelection != null) {
         for(SortRef sortRef : sortRefs) {
            if(!containsColumn(sortRef.getDataRef(), allColumns)) {
               continue;
            }

            VSSortRefModel sortRefModel = new VSSortRefModel();
            sortRefModel.setName(sortRef.getDataRef().getName());
            sortRefModel.setView(sortRef.getDataRef().toView());
            sortRefModel.setOrder(sortRef.getOrder());
            columnSortList.add(sortRefModel);
         }

         for(int i = 0; i < columnSelection.getAttributeCount(); i++) {
            DataRef ref = columnSelection.getAttribute(i);

            if(containsColumn(ref, sortRefs)) {
               continue;
            }

            VSSortRefModel sortRefModel = new VSSortRefModel();
            sortRefModel.setName(ref.getName());
            sortRefModel.setView(ref.toView());
            sortRefModel.setOrder(StyleConstants.SORT_NONE);
            columnNoneList.add(sortRefModel);
         }
      }

      VSSortingDialogModel vsSortingDialogModel = new VSSortingDialogModel();
      VSSortingPaneModel vsSortingPaneModel = vsSortingDialogModel.getVsSortingPaneModel();
      vsSortingPaneModel.setColumnSortList(columnSortList.toArray(new VSSortRefModel[0]));
      vsSortingPaneModel.setColumnNoneList(columnNoneList.toArray(new VSSortRefModel[0]));

      return vsSortingDialogModel;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void setVSSortingDialogModel(@ClusterProxyKey String vsId, String objectId,
                                       VSSortingDialogModel model,Principal principal,
                                       CommandDispatcher dispatcher) throws Exception
   {
      RuntimeViewsheet rvs =
         vsObjectService.getRuntimeViewsheet(vsId, principal);
      Viewsheet viewsheet = rvs.getViewsheet();
      CalcTableVSAssembly assembly = (CalcTableVSAssembly) viewsheet.getAssembly(objectId);
      CalcTableVSAssemblyInfo assemblyInfo = (CalcTableVSAssemblyInfo) assembly.getVSAssemblyInfo();
      SourceInfo sourceInfo = assemblyInfo.getSourceInfo();
      ColumnSelection columnSelection = sourceInfo == null ? null :
         vsColumnHandler.getTableColumns(rvs, sourceInfo.getSource(), null, null, null,
                                        false, false, true, false, false, true, principal);
      SortInfo sortInfo = new SortInfo();

      if(columnSelection != null) {
         for(VSSortRefModel vsSortRefModel : model.getVsSortingPaneModel().getColumnSortList()) {
            SortRef sortRef = new SortRef();
            DataRef ref = columnSelection.getAttribute(vsSortRefModel.getName());
            sortRef.setDataRef(ref);
            sortRef.setOrder(vsSortRefModel.getOrder());
            sortInfo.addSort(sortRef);
         }
      }

      assemblyInfo.setSortInfo(sortInfo);
      this.vsAssemblyInfoHandler.apply(rvs, assemblyInfo, viewsheetService, false, false, true, false, dispatcher);

      return null;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public TextInputPropertyDialogModel getTextInputPropertyDialogModel(@ClusterProxyKey String runtimeId,
                                                                       String objectId, Principal principal) throws Exception
   {
      RuntimeViewsheet rvs;
      Viewsheet vs;
      TextInputVSAssembly textInputAssembly;
      TextInputVSAssemblyInfo textInputAssemblyInfo;

      try {
         rvs = viewsheetService.getViewsheet(runtimeId, principal);
         vs = rvs.getViewsheet();
         textInputAssembly = (TextInputVSAssembly) vs.getAssembly(objectId);
         textInputAssemblyInfo = (TextInputVSAssemblyInfo) textInputAssembly.getVSAssemblyInfo();
      }
      catch(Exception e) {
         throw e;
      }

      TextInputPropertyDialogModel result = new TextInputPropertyDialogModel();
      TextInputGeneralPaneModel textInputGeneralPaneModel = result.getTextInputGeneralPaneModel();
      GeneralPropPaneModel generalPropPaneModel = textInputGeneralPaneModel.getGeneralPropPaneModel();
      SizePositionPaneModel sizePositionPaneModel =
         textInputGeneralPaneModel.getSizePositionPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel = generalPropPaneModel.getBasicGeneralPaneModel();
      DataInputPaneModel dataInputPaneModel = result.getDataInputPaneModel();
      TextInputColumnOptionPaneModel textInputColumnOptionPaneModel = result.getTextInputColumnOptionPaneModel();
      InputLabelPaneModel inputLabelPaneModel = result.getInputLabelPaneModel();
      ClickableScriptPaneModel.Builder clickableScriptPaneModel = ClickableScriptPaneModel.builder();
      String defaultText = textInputAssemblyInfo.getDefaultTextValue();
      defaultText = StringUtils.isBlank(defaultText) ? null : defaultText;

      generalPropPaneModel.setShowEnabledGroup(true);
      generalPropPaneModel.setEnabled(textInputAssemblyInfo.getEnabledValue());
      generalPropPaneModel.setShowSubmitCheckbox(true);
      generalPropPaneModel.setSubmitOnChange(Boolean.valueOf(textInputAssemblyInfo.getSubmitOnChangeValue()));

      Point pos = dialogService.getAssemblyPosition(textInputAssemblyInfo, vs);
      Dimension size = dialogService.getAssemblySize(textInputAssemblyInfo, vs);

      sizePositionPaneModel.setPositions(pos, size);
      VSDialogService.readSizeFollowsDensity(textInputAssemblyInfo, sizePositionPaneModel, true);
      sizePositionPaneModel.setContainer(textInputAssembly.getContainer() != null);

      basicGeneralPaneModel.setName(textInputAssemblyInfo.getAbsoluteName());
      basicGeneralPaneModel.setPrimary(textInputAssemblyInfo.isPrimary());
      basicGeneralPaneModel.setVisible(textInputAssemblyInfo.getVisibleValue());
      basicGeneralPaneModel.setObjectNames(
         this.vsObjectPropertyService.getObjectNames(vs, textInputAssemblyInfo.getAbsoluteName()));
      basicGeneralPaneModel.setRefresh(textInputAssemblyInfo.isRefresh());

      textInputGeneralPaneModel.setToolTip(textInputAssemblyInfo.getToolTipValue());
      textInputGeneralPaneModel.setDefaultText(defaultText);
      textInputGeneralPaneModel.setInsetStyle(textInputAssemblyInfo.isInsetStyle());
      textInputGeneralPaneModel.setMultiLine(textInputAssemblyInfo.isMultiline());

      getTableName(textInputAssemblyInfo, dataInputPaneModel);
      dataInputPaneModel.setColumnValue(textInputAssemblyInfo.getColumnValue());
      dataInputPaneModel.setRowValue(textInputAssemblyInfo.getRowValue());
      dataInputPaneModel.setTargetTree(getInputTablesTree(rvs, false, principal));
      dataInputPaneModel.setWriteBackDirectly(textInputAssemblyInfo.getWriteBackValue());

      ColumnOption columnOption = textInputAssemblyInfo.getColumnOption();
      String optionType = columnOption.getType();
      textInputColumnOptionPaneModel.setType(optionType);

      if(optionType.equals(ColumnOption.TEXT)) {
         TextEditorModel textEditorModel = textInputColumnOptionPaneModel.getTextEditorModel();
         textEditorModel.setPattern(((TextColumnOption) columnOption).getPattern());
         textEditorModel.setErrorMessage(columnOption.getMessage());
      }
      else if(optionType.equals(ColumnOption.DATE)) {
         DateEditorModel dateEditorModel = textInputColumnOptionPaneModel.getDateEditorModel();
         dateEditorModel.setMinimum(((DateColumnOption) columnOption).getMin());
         dateEditorModel.setMaximum(((DateColumnOption) columnOption).getMax());
         dateEditorModel.setErrorMessage(columnOption.getMessage());
      }
      else if(optionType.equals(ColumnOption.INTEGER)) {
         IntegerEditorModel integerEditorModel = textInputColumnOptionPaneModel.getIntegerEditorModel();
         IntegerColumnOption integerColumnOption = (IntegerColumnOption) columnOption;
         Integer min = integerColumnOption.getMin() == Integer.MIN_VALUE ?
            null : integerColumnOption.getMin();
         Integer max = integerColumnOption.getMax() == Integer.MAX_VALUE ?
            null : integerColumnOption.getMax();
         integerEditorModel.setMinimum(min);
         integerEditorModel.setMaximum(max);
         integerEditorModel.setErrorMessage(columnOption.getMessage());
      }
      else if(optionType.equals(ColumnOption.FLOAT)) {
         FloatEditorModel floatEditorModel = textInputColumnOptionPaneModel.getFloatEditorModel();
         FloatColumnOption floatColumnOption = (FloatColumnOption) columnOption;
         Float min = floatColumnOption.getMin() == null ?
            null : Float.parseFloat(floatColumnOption.getMin());
         Float max = floatColumnOption.getMax() == null ?
            null : Float.parseFloat(floatColumnOption.getMax());
         floatEditorModel.setMinimum(min);
         floatEditorModel.setMaximum(max);
         floatEditorModel.setErrorMessage(columnOption.getMessage());
      }
      else if(optionType.equals(ColumnOption.PASSWORD)) {
         TextEditorModel passwordEditorModel =
            textInputColumnOptionPaneModel.getPasswordEditorModel();
         passwordEditorModel.setPattern(
            ((PasswordColumnOption) columnOption).getPattern());
         passwordEditorModel.setErrorMessage(columnOption.getMessage());
      }

      LabelInfo labelInfo = textInputAssemblyInfo.getLabelInfo();

      inputLabelPaneModel.setLabelText(labelInfo.getLabelTextValue());
      inputLabelPaneModel.setLabelGap(labelInfo.getLabelGapValue());
      inputLabelPaneModel.setLabelPosition(labelInfo.getLabelPositionValue());
      inputLabelPaneModel.setShowLabel(labelInfo.getLabelVisibleValue());

      clickableScriptPaneModel.scriptEnabled(textInputAssemblyInfo.isScriptEnabled());
      String script = textInputAssemblyInfo.getScript() == null ? "" : textInputAssemblyInfo.getScript();
      String onClick = textInputAssemblyInfo.getOnClick() == null ? "" :textInputAssemblyInfo.getOnClick();
      clickableScriptPaneModel.scriptExpression(script);
      clickableScriptPaneModel.onClickExpression(onClick);
      result.setClickableScriptPaneModel(clickableScriptPaneModel.build());

      return result;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void setTextInputPropertyDialogModel(@ClusterProxyKey String vsId, String objectId,
                                               TextInputPropertyDialogModel value, String linkUri,
                                               Principal principal, CommandDispatcher commandDispatcher) throws Exception
   {
      RuntimeViewsheet viewsheet;
      TextInputVSAssemblyInfo textInputAssemblyInfo;

      try {
         viewsheet = viewsheetService.getViewsheet(vsId, principal);
         TextInputVSAssembly textInputAssembly = (TextInputVSAssembly)
            viewsheet.getViewsheet().getAssembly(objectId);
         textInputAssemblyInfo = (TextInputVSAssemblyInfo)
            Tool.clone(textInputAssembly.getVSAssemblyInfo());
      }
      catch(Exception e) {
         throw e;
      }

      TextInputGeneralPaneModel textInputGeneralPaneModel = value.getTextInputGeneralPaneModel();
      GeneralPropPaneModel generalPropPaneModel =
         textInputGeneralPaneModel.getGeneralPropPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel = generalPropPaneModel.getBasicGeneralPaneModel();
      SizePositionPaneModel sizePositionPaneModel =
         textInputGeneralPaneModel.getSizePositionPaneModel();
      DataInputPaneModel dataInputPaneModel = value.getDataInputPaneModel();
      TextInputColumnOptionPaneModel textInputColumnOptionPaneModel =
         value.getTextInputColumnOptionPaneModel();
      InputLabelPaneModel inputLabelPaneModel = value.getInputLabelPaneModel();
      ClickableScriptPaneModel clickableScriptPaneModel = value.getClickableScriptPaneModel();

      textInputAssemblyInfo.setEnabledValue(generalPropPaneModel.getEnabled());
      textInputAssemblyInfo.setSubmitOnChangeValue(generalPropPaneModel.isSubmitOnChange() + "");

      textInputAssemblyInfo.setPrimary(basicGeneralPaneModel.isPrimary());
      textInputAssemblyInfo.setVisibleValue(basicGeneralPaneModel.getVisible());
      textInputAssemblyInfo.setRefreshValue(basicGeneralPaneModel.isRefresh() + "");

      dialogService.setAssemblySizeFollowingDensity(
         textInputAssemblyInfo, sizePositionPaneModel, viewsheet.getViewsheet());
      dialogService.setAssemblyPosition(textInputAssemblyInfo, sizePositionPaneModel);

      textInputAssemblyInfo.setToolTipValue(textInputGeneralPaneModel.getToolTip());
      textInputAssemblyInfo.setDefaultTextValue(textInputGeneralPaneModel.getDefaultText());
      textInputAssemblyInfo.setInsetStyle(textInputGeneralPaneModel.isInsetStyle());
      textInputAssemblyInfo.setMultiline(textInputGeneralPaneModel.isMultiLine());

      String table = resolveInputTableBinding(viewsheet.getViewsheet().getBaseWorksheet(),
         viewsheet.getViewsheet(), dataInputPaneModel.getTable(),
         dataInputPaneModel.getColumnValue());
      textInputAssemblyInfo.setTableName(table == null ? "" : table);
      textInputAssemblyInfo.setColumnValue(dataInputPaneModel.getColumnValue());
      textInputAssemblyInfo.setRowValue(dataInputPaneModel.getRowValue());
      textInputAssemblyInfo.setVariable(table != null && table.startsWith("$(") &&
                                           table.endsWith(")"));
      textInputAssemblyInfo.setWriteBackValue(dataInputPaneModel.isWriteBackDirectly());

      String optionType = textInputColumnOptionPaneModel.getType();

      if(optionType.equals(ColumnOption.TEXT)) {
         TextEditorModel textEditorModel = textInputColumnOptionPaneModel.getTextEditorModel();
         TextColumnOption textColumnOption = new TextColumnOption(textEditorModel.getPattern(),
                                                                  textEditorModel.getErrorMessage(),
                                                                  true);
         textInputAssemblyInfo.setColumnOption(textColumnOption);
      }
      else if(optionType.equals(ColumnOption.DATE)) {
         DateEditorModel dateEditorModel = textInputColumnOptionPaneModel.getDateEditorModel();
         DateColumnOption dateColumnOption = new DateColumnOption(dateEditorModel.getMaximum(),
                                                                  dateEditorModel.getMinimum(),
                                                                  dateEditorModel.getErrorMessage(),
                                                                  true);
         textInputAssemblyInfo.setColumnOption(dateColumnOption);
      }
      else if(optionType.equals(ColumnOption.INTEGER)) {
         IntegerEditorModel integerEditorModel =
            textInputColumnOptionPaneModel.getIntegerEditorModel();
         IntegerColumnOption integerColumnOption = new IntegerColumnOption(
            integerEditorModel.getMaximum(),
            integerEditorModel.getMinimum(),
            integerEditorModel.getErrorMessage(),
            true);
         textInputAssemblyInfo.setColumnOption(integerColumnOption);
      }
      else if(optionType.equals(ColumnOption.FLOAT)) {
         FloatEditorModel floatEditorModel = textInputColumnOptionPaneModel.getFloatEditorModel();
         String max = floatEditorModel.getMaximum() == null ?
            null : floatEditorModel.getMaximum() + "";
         String min = floatEditorModel.getMinimum() == null ?
            null : floatEditorModel.getMinimum() + "";
         FloatColumnOption floatColumnOption =
            new FloatColumnOption(max, min, floatEditorModel.getErrorMessage(), true);
         textInputAssemblyInfo.setColumnOption(floatColumnOption);
      }
      else if(optionType.equals(ColumnOption.PASSWORD)) {
         TextEditorModel passwordEditorModel =
            textInputColumnOptionPaneModel.getPasswordEditorModel();
         PasswordColumnOption passwordColumnOption = new PasswordColumnOption(
            passwordEditorModel.getPattern(),
            passwordEditorModel.getErrorMessage(), true);
         textInputAssemblyInfo.setColumnOption(passwordColumnOption);
      }

      LabelInfo labelInfo = textInputAssemblyInfo.getLabelInfo();
      labelInfo.setLabelTextValue(inputLabelPaneModel.getLabelText());
      labelInfo.setLabelGapValue(inputLabelPaneModel.getLabelGap());
      labelInfo.setLabelPositionValue(inputLabelPaneModel.getLabelPosition());
      labelInfo.setLabelVisibleValue(inputLabelPaneModel.isShowLabel() + "");

      textInputAssemblyInfo.setScriptEnabled(clickableScriptPaneModel.scriptEnabled());
      textInputAssemblyInfo.setScript(clickableScriptPaneModel.scriptExpression());
      textInputAssemblyInfo.setOnClick(clickableScriptPaneModel.onClickExpression());

      this.vsObjectPropertyService.editObjectProperty(
         viewsheet, textInputAssemblyInfo, objectId, basicGeneralPaneModel.getName(), linkUri,
         principal, commandDispatcher);

      return null;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public SliderPropertyDialogModel getSliderPropertyDialogModel(@ClusterProxyKey String runtimeId,
                                                                 String objectId, Principal principal) throws Exception
   {
      RuntimeViewsheet rvs;
      Viewsheet vs;
      SliderVSAssembly sliderAssembly;
      SliderVSAssemblyInfo sliderAssemblyInfo;

      try {
         rvs = viewsheetService.getViewsheet(runtimeId, principal);
         vs = rvs.getViewsheet();
         sliderAssembly = (SliderVSAssembly) vs.getAssembly(objectId);
         sliderAssemblyInfo = (SliderVSAssemblyInfo) sliderAssembly.getVSAssemblyInfo();
      }
      catch(Exception e) {
         throw e;
      }

      if(sliderAssembly == null) {
         throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Slider not found: " + objectId);
      }

      sliderAssemblyInfo = (SliderVSAssemblyInfo) sliderAssembly.getVSAssemblyInfo();

      SliderPropertyDialogModel result = new SliderPropertyDialogModel();
      SliderGeneralPaneModel sliderGeneralPaneModel = result.getSliderGeneralPaneModel();
      NumericRangePaneModel numericRangePaneModel = sliderGeneralPaneModel.getNumericRangePaneModel();
      GeneralPropPaneModel generalPropPaneModel = sliderGeneralPaneModel.getGeneralPropPaneModel();
      SizePositionPaneModel sizePositionPaneModel =
         sliderGeneralPaneModel.getSizePositionPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel = generalPropPaneModel.getBasicGeneralPaneModel();
      DataInputPaneModel dataInputPaneModel = result.getDataInputPaneModel();
      SliderAdvancedPaneModel sliderAdvancedPaneModel = result.getSliderAdvancedPaneModel();
      SliderLabelPaneModel sliderLabelPaneModel = sliderAdvancedPaneModel.getSliderLabelPaneModel();
      InputLabelPaneModel inputLabelPaneModel = result.getInputLabelPaneModel();
      VSAssemblyScriptPaneModel.Builder vsAssemblyScriptPaneModel = VSAssemblyScriptPaneModel.builder();

      numericRangePaneModel.setMinimum(sliderAssemblyInfo.getMinValue());
      numericRangePaneModel.setMaximum(sliderAssemblyInfo.getMaxValue());
      numericRangePaneModel.setIncrement(sliderAssemblyInfo.getIncrementValue());

      generalPropPaneModel.setShowEnabledGroup(true);
      generalPropPaneModel.setEnabled(sliderAssemblyInfo.getEnabledValue());
      generalPropPaneModel.setShowSubmitCheckbox(true);
      generalPropPaneModel.setSubmitOnChange(Boolean.valueOf(sliderAssemblyInfo.getSubmitOnChangeValue()));

      Point pos = dialogService.getAssemblyPosition(sliderAssemblyInfo, vs);
      Dimension size = dialogService.getAssemblySize(sliderAssemblyInfo, vs);

      sizePositionPaneModel.setPositions(pos, size);
      sizePositionPaneModel.setContainer(sliderAssembly.getContainer() != null);

      basicGeneralPaneModel.setName(sliderAssemblyInfo.getAbsoluteName());
      basicGeneralPaneModel.setPrimary(sliderAssemblyInfo.isPrimary());
      basicGeneralPaneModel.setVisible(sliderAssemblyInfo.getVisibleValue());
      basicGeneralPaneModel.setObjectNames(
         this.vsObjectPropertyService.getObjectNames(vs, sliderAssemblyInfo.getAbsoluteName()));
      basicGeneralPaneModel.setRefresh(sliderAssemblyInfo.isRefresh());

      getTableName(sliderAssemblyInfo, dataInputPaneModel);
      dataInputPaneModel.setColumnValue(sliderAssemblyInfo.getColumnValue());
      dataInputPaneModel.setRowValue(sliderAssemblyInfo.getRowValue());
      dataInputPaneModel.setTargetTree(getInputTablesTree(rvs, false, principal));
      dataInputPaneModel.setWriteBackDirectly(sliderAssemblyInfo.getWriteBackValue());

      sliderLabelPaneModel.setShowLabel(true);
      sliderLabelPaneModel.setTick(sliderAssemblyInfo.getTickVisibleValue());
      sliderLabelPaneModel.setCurrentValue(sliderAssemblyInfo.getCurrentVisibleValue());
      sliderLabelPaneModel.setLabel(sliderAssemblyInfo.getLabelVisibleValue());
      sliderLabelPaneModel.setMinimum(sliderAssemblyInfo.getMinVisibleValue());
      sliderLabelPaneModel.setMaximum(sliderAssemblyInfo.getMaxVisibleValue());

      sliderAdvancedPaneModel.setSnap(sliderAssemblyInfo.isSnap());

      LabelInfo labelInfo = sliderAssemblyInfo.getLabelInfo();

      inputLabelPaneModel.setLabelText(labelInfo.getLabelTextValue());
      inputLabelPaneModel.setLabelGap(labelInfo.getLabelGapValue());
      inputLabelPaneModel.setLabelPosition(labelInfo.getLabelPositionValue());
      inputLabelPaneModel.setShowLabel(labelInfo.getLabelVisibleValue());

      vsAssemblyScriptPaneModel.scriptEnabled(sliderAssemblyInfo.isScriptEnabled());
      vsAssemblyScriptPaneModel.expression(sliderAssemblyInfo.getScript() == null ?
                                              "" : sliderAssemblyInfo.getScript());
      result.setVsAssemblyScriptPaneModel(vsAssemblyScriptPaneModel.build());

      return result;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void setSliderPropertyDialogModel(@ClusterProxyKey String vsId, String objectId,
                                            SliderPropertyDialogModel value,String linkUri, Principal principal,
                                            CommandDispatcher commandDispatcher) throws Exception
   {
      RuntimeViewsheet viewsheet;
      SliderVSAssemblyInfo sliderAssemblyInfo;
      SliderVSAssembly sliderAssembly;

      try {
         viewsheet = viewsheetService.getViewsheet(vsId, principal);
         sliderAssembly = (SliderVSAssembly) viewsheet.getViewsheet().getAssembly(objectId);
      }
      catch(Exception e) {
         throw e;
      }

      if(sliderAssembly == null) {
         throw new MessageException("Slider not found: " + objectId);
      }

      sliderAssemblyInfo = (SliderVSAssemblyInfo) Tool.clone(sliderAssembly.getVSAssemblyInfo());

      SliderGeneralPaneModel sliderGeneralPaneModel = value.getSliderGeneralPaneModel();
      NumericRangePaneModel numericRangePaneModel = sliderGeneralPaneModel.getNumericRangePaneModel();
      GeneralPropPaneModel generalPropPaneModel = sliderGeneralPaneModel.getGeneralPropPaneModel();
      SizePositionPaneModel sizePositionPaneModel =
         sliderGeneralPaneModel.getSizePositionPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel = generalPropPaneModel.getBasicGeneralPaneModel();
      DataInputPaneModel dataInputPaneModel = value.getDataInputPaneModel();
      SliderAdvancedPaneModel sliderAdvancedPaneModel = value.getSliderAdvancedPaneModel();
      SliderLabelPaneModel sliderLabelPaneModel = sliderAdvancedPaneModel.getSliderLabelPaneModel();
      InputLabelPaneModel inputLabelPaneModel = value.getInputLabelPaneModel();
      VSAssemblyScriptPaneModel vsAssemblyScriptPaneModel = value.getVsAssemblyScriptPaneModel();

      sliderAssemblyInfo.setEnabledValue(generalPropPaneModel.getEnabled());
      sliderAssemblyInfo.setSubmitOnChangeValue(generalPropPaneModel.isSubmitOnChange() + "");
      sliderAssemblyInfo.setRefreshValue(basicGeneralPaneModel.isRefresh() + "");

      dialogService.setAssemblySize(sliderAssemblyInfo, sizePositionPaneModel);
      dialogService.setAssemblyPosition(sliderAssemblyInfo, sizePositionPaneModel);

      sliderAssemblyInfo.setMinValue(numericRangePaneModel.getMinimum());
      sliderAssemblyInfo.setMaxValue(numericRangePaneModel.getMaximum());

      // a script or variable bound written just above has no runtime value yet, and getMin()/
      // getMax() then report the 0/100 fallback instead of the bound, so only a static side
      // can be clamped against
      boolean clampMin = !VSUtil.isDynamicValue(sliderAssemblyInfo.getMinValue());
      boolean clampMax = !VSUtil.isDynamicValue(sliderAssemblyInfo.getMaxValue());

      if(clampMin && sliderAssemblyInfo.getSelectedObject() instanceof Number &&
         ((Number) sliderAssemblyInfo.getSelectedObject()).doubleValue() < sliderAssemblyInfo.getMin()){
         sliderAssemblyInfo.setSelectedObject(sliderAssemblyInfo.getMin());
      }

      if(clampMax && sliderAssemblyInfo.getSelectedObject() instanceof Number &&
         ((Number) sliderAssemblyInfo.getSelectedObject()).doubleValue() > sliderAssemblyInfo.getMax()){
         sliderAssemblyInfo.setSelectedObject(sliderAssemblyInfo.getMax());
      }

      sliderAssemblyInfo.setIncrementValue(numericRangePaneModel.getIncrement());

      sliderAssemblyInfo.setPrimary(basicGeneralPaneModel.isPrimary());
      sliderAssemblyInfo.setVisibleValue(basicGeneralPaneModel.getVisible());

      String table = resolveInputTableBinding(viewsheet.getViewsheet().getBaseWorksheet(),
         viewsheet.getViewsheet(), dataInputPaneModel.getTable(),
         dataInputPaneModel.getColumnValue());
      sliderAssemblyInfo.setTableName(table == null ? "" : table);
      sliderAssemblyInfo.setColumnValue(dataInputPaneModel.getColumnValue());
      sliderAssemblyInfo.setRowValue(dataInputPaneModel.getRowValue());
      sliderAssemblyInfo.setVariable(table != null && table.startsWith("$(") && table.endsWith(")"));
      sliderAssemblyInfo.setWriteBackValue(dataInputPaneModel.isWriteBackDirectly());

      sliderAssemblyInfo.setTickVisibleValue(sliderLabelPaneModel.isTick());
      sliderAssemblyInfo.setCurrentVisibleValue(sliderLabelPaneModel.isCurrentValue());
      sliderAssemblyInfo.setLabelVisibleValue(sliderLabelPaneModel.isLabel());
      sliderAssemblyInfo.setMinVisibleValue(sliderLabelPaneModel.isMinimum());
      sliderAssemblyInfo.setMaxVisibleValue(sliderLabelPaneModel.isMaximum());

      sliderAssemblyInfo.setSnapValue(sliderAdvancedPaneModel.isSnap());

      LabelInfo labelInfo = sliderAssemblyInfo.getLabelInfo();
      labelInfo.setLabelTextValue(inputLabelPaneModel.getLabelText());
      labelInfo.setLabelGapValue(inputLabelPaneModel.getLabelGap());
      labelInfo.setLabelPositionValue(inputLabelPaneModel.getLabelPosition());
      labelInfo.setLabelVisibleValue(inputLabelPaneModel.isShowLabel() + "");

      sliderAssemblyInfo.setScriptEnabled(vsAssemblyScriptPaneModel.scriptEnabled());
      sliderAssemblyInfo.setScript(vsAssemblyScriptPaneModel.expression());

      this.vsObjectPropertyService.editObjectProperty(
         viewsheet, sliderAssemblyInfo, objectId, basicGeneralPaneModel.getName(), linkUri,
         principal, commandDispatcher);

      return null;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public RadioButtonPropertyDialogModel getRadioButtonPropertyModel(@ClusterProxyKey String runtimeId,
                                                                     String objectId, Principal principal) throws Exception
   {
      RuntimeViewsheet rvs;
      Viewsheet vs;
      RadioButtonVSAssemblyInfo radioButtonAssemblyInfo;

      try {
         rvs = viewsheetService.getViewsheet(runtimeId, principal);
         vs = rvs.getViewsheet();
         RadioButtonVSAssembly radioButtonAssembly = (RadioButtonVSAssembly) vs.getAssembly(objectId);
         radioButtonAssemblyInfo = (RadioButtonVSAssemblyInfo) radioButtonAssembly.getVSAssemblyInfo();
      }
      catch(Exception e) {
         throw e;
      }

      RadioButtonPropertyDialogModel result = new RadioButtonPropertyDialogModel();
      RadioButtonGeneralPaneModel radioButtonGeneralPaneModel =
         result.getRadioButtonGeneralPaneModel();
      TitlePropPaneModel titlePropPaneModel =
         radioButtonGeneralPaneModel.getTitlePropPaneModel();
      GeneralPropPaneModel generalPropPaneModel =
         radioButtonGeneralPaneModel.getGeneralPropPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel =
         generalPropPaneModel.getBasicGeneralPaneModel();
      ListValuesPaneModel listValuesPaneModel =
         radioButtonGeneralPaneModel.getListValuesPaneModel();
      SizePositionPaneModel sizePositionPaneModel =
         radioButtonGeneralPaneModel.getSizePositionPaneModel();
      ComboBoxEditorModel radioButtonEditorModel =
         listValuesPaneModel.getComboBoxEditorModel();
      SelectionListDialogModel selectionListDialogModel =
         radioButtonEditorModel.getSelectionListDialogModel();
      SelectionListEditorModel selectionListEditorModel =
         selectionListDialogModel.getSelectionListEditorModel();
      VariableListDialogModel variableListDialogModel =
         radioButtonEditorModel.getVariableListDialogModel();
      DataInputPaneModel dataInputPaneModel = result.getDataInputPaneModel();
      VSAssemblyScriptPaneModel.Builder vsAssemblyScriptPaneModel =
         VSAssemblyScriptPaneModel.builder();

      titlePropPaneModel.setVisible(radioButtonAssemblyInfo.getTitleVisibleValue());
      titlePropPaneModel.setTitle(radioButtonAssemblyInfo.getTitleValue());

      generalPropPaneModel.setShowEnabledGroup(true);
      generalPropPaneModel.setEnabled(radioButtonAssemblyInfo.getEnabledValue());
      generalPropPaneModel.setShowSubmitCheckbox(true);
      generalPropPaneModel.setSubmitOnChange(
         Boolean.valueOf(radioButtonAssemblyInfo.getSubmitOnChangeValue()));

      basicGeneralPaneModel.setName(radioButtonAssemblyInfo.getAbsoluteName());
      basicGeneralPaneModel.setPrimary(radioButtonAssemblyInfo.isPrimary());
      basicGeneralPaneModel.setVisible(radioButtonAssemblyInfo.getVisibleValue());
      basicGeneralPaneModel.setObjectNames(this.vsObjectPropertyService.getObjectNames(
         vs, radioButtonAssemblyInfo.getAbsoluteName()));
      basicGeneralPaneModel.setRefresh(radioButtonAssemblyInfo.isRefresh());

      listValuesPaneModel.setSortType(radioButtonAssemblyInfo.getSortTypeValue());
      listValuesPaneModel.setEmbeddedDataDown(
         radioButtonAssemblyInfo.isEmbeddedDataDownValue());

      Point pos = dialogService.getAssemblyPosition(radioButtonAssemblyInfo, vs);
      Dimension size = dialogService.getAssemblySize(radioButtonAssemblyInfo, vs);

      sizePositionPaneModel.setPositions(pos, size);
      VSDialogService.readOptionHeights(radioButtonAssemblyInfo, sizePositionPaneModel);
      VSDialogService.readSizeFollowsDensity(radioButtonAssemblyInfo, sizePositionPaneModel, true);

      ListData listData = radioButtonAssemblyInfo.getListData() == null ?
         new ListData() : radioButtonAssemblyInfo.getListData();
      radioButtonEditorModel.setDataType(radioButtonAssemblyInfo.getEmbeddedDataType());

      switch(radioButtonAssemblyInfo.getSourceType()) {
      case ListInputVSAssembly.EMBEDDED_SOURCE:
         radioButtonEditorModel.setEmbedded(true);
         break;
      case ListInputVSAssembly.BOUND_SOURCE:
         radioButtonEditorModel.setQuery(true);
         break;
      case ListInputVSAssembly.MERGE_SOURCE:
         radioButtonEditorModel.setEmbedded(true);
         radioButtonEditorModel.setQuery(true);
         break;
      }

      // keep consistent of the data type
      if(!Objects.equals(listData.getDataType(), radioButtonAssemblyInfo.getEmbeddedDataType())) {
         listData.setDataType(radioButtonAssemblyInfo.getEmbeddedDataType());
      }

      List<String> values = new ArrayList<>();
      String dtype = listData.getDataType();

      for(Object val : listData.getValues()) {
         values.add(val == null ? null : Tool.getDataString(val));
      }

      variableListDialogModel.setDataType(dtype);
      variableListDialogModel.setLabels(listData.getLabels());
      variableListDialogModel.setValues(values.toArray(new String[0]));

      ListBindingInfo listBindingInfo = radioButtonAssemblyInfo.getListBindingInfo();
      List<String[]> tablesList = getInputTablesArray(rvs, principal);
      selectionListEditorModel.setTables(tablesList.get(0));
      selectionListEditorModel.setLocalizedTables(tablesList.get(1));
      selectionListEditorModel.setLTablesDescription(tablesList.get(2));
      selectionListEditorModel.setForm(radioButtonAssemblyInfo.isForm());

      if(listBindingInfo != null) {
         selectionListEditorModel.setTable(listBindingInfo.getTableName());
         selectionListEditorModel.setColumn(
            listBindingInfo.getLabelColumn() == null ?
               "" : listBindingInfo.getLabelColumn().getName());
         selectionListEditorModel.setValue(
            listBindingInfo.getValueColumn() == null ?
               "" : listBindingInfo.getValueColumn().getName());
         selectionListEditorModel.setDataType(listBindingInfo.getDataType());
      }

      getTableName(radioButtonAssemblyInfo, dataInputPaneModel);
      dataInputPaneModel.setColumnValue(radioButtonAssemblyInfo.getColumnValue());
      dataInputPaneModel.setWriteBackDirectly(radioButtonAssemblyInfo.getWriteBackValue());
      dataInputPaneModel.setRowValue(radioButtonAssemblyInfo.getRowValue());
      dataInputPaneModel.setTargetTree(getInputTablesTree(rvs, false, principal));
      dataInputPaneModel.setVariable(radioButtonAssemblyInfo.isVariable());

      //set variable name
      if(dataInputPaneModel.isVariable()) {
         dataInputPaneModel.setTable(radioButtonAssemblyInfo.getTableName());
      }

      vsAssemblyScriptPaneModel.scriptEnabled(radioButtonAssemblyInfo.isScriptEnabled());
      vsAssemblyScriptPaneModel.expression(radioButtonAssemblyInfo.getScript() == null ?
                                              "" : radioButtonAssemblyInfo.getScript());
      result.setVsAssemblyScriptPaneModel(vsAssemblyScriptPaneModel.build());

      return result;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void setRadioButtonPropertyModel(@ClusterProxyKey String vsId, String objectId,
                                           RadioButtonPropertyDialogModel value, String linkUri,
                                           Principal principal, CommandDispatcher commandDispatcher) throws Exception
   {
      RuntimeViewsheet viewsheet;
      RadioButtonVSAssemblyInfo radioButtonAssemblyInfo;

      try {
         ViewsheetService engine = viewsheetService;
         viewsheet = engine.getViewsheet(vsId, principal);
         RadioButtonVSAssembly radioButtonAssembly = (RadioButtonVSAssembly) viewsheet.getViewsheet().getAssembly(objectId);
         radioButtonAssemblyInfo = (RadioButtonVSAssemblyInfo) Tool.clone(radioButtonAssembly.getVSAssemblyInfo());
      }
      catch(Exception e) {
         throw e;
      }

      RadioButtonGeneralPaneModel radioButtonGeneralPaneModel = value.getRadioButtonGeneralPaneModel();
      TitlePropPaneModel titlePropPaneModel = radioButtonGeneralPaneModel.getTitlePropPaneModel();
      GeneralPropPaneModel generalPropPaneModel = radioButtonGeneralPaneModel.getGeneralPropPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel = generalPropPaneModel.getBasicGeneralPaneModel();
      ListValuesPaneModel listValuesPaneModel = radioButtonGeneralPaneModel.getListValuesPaneModel();
      SizePositionPaneModel sizePositionPaneModel =
         radioButtonGeneralPaneModel.getSizePositionPaneModel();
      ComboBoxEditorModel radioButtonEditorModel = listValuesPaneModel.getComboBoxEditorModel();
      SelectionListDialogModel selectionListDialogModel = radioButtonEditorModel.getSelectionListDialogModel();
      SelectionListEditorModel selectionListEditorModel = selectionListDialogModel.getSelectionListEditorModel();
      VariableListDialogModel variableListDialogModel = radioButtonEditorModel.getVariableListDialogModel();
      DataInputPaneModel dataInputPaneModel = value.getDataInputPaneModel();
      VSAssemblyScriptPaneModel vsAssemblyScriptPaneModel = value.getVsAssemblyScriptPaneModel();

      radioButtonAssemblyInfo.setTitleVisibleValue(titlePropPaneModel.isVisible());
      radioButtonAssemblyInfo.setTitleValue(titlePropPaneModel.getTitle());

      radioButtonAssemblyInfo.setEnabledValue(generalPropPaneModel.getEnabled());
      radioButtonAssemblyInfo.setSubmitOnChangeValue(generalPropPaneModel.isSubmitOnChange() + "");

      radioButtonAssemblyInfo.setPrimary(basicGeneralPaneModel.isPrimary());
      radioButtonAssemblyInfo.setVisibleValue(basicGeneralPaneModel.getVisible());
      radioButtonAssemblyInfo.setRefreshValue(basicGeneralPaneModel.isRefresh() + "");

      dialogService.applyOptionListSize(
         radioButtonAssemblyInfo, sizePositionPaneModel, viewsheet.getViewsheet());
      dialogService.setAssemblyPosition(radioButtonAssemblyInfo, sizePositionPaneModel);

      setListValues(radioButtonAssemblyInfo, value, viewsheet, principal);

      String table = resolveInputTableBinding(viewsheet.getViewsheet().getBaseWorksheet(),
         viewsheet.getViewsheet(), dataInputPaneModel.getTable(),
         dataInputPaneModel.getColumnValue());
      radioButtonAssemblyInfo.setTableName(table == null ? "" : table);
      radioButtonAssemblyInfo.setColumnValue(dataInputPaneModel.getColumnValue());
      radioButtonAssemblyInfo.setRowValue(dataInputPaneModel.getRowValue());
      radioButtonAssemblyInfo.setVariable(resolvesToVariableBinding(
         viewsheet.getViewsheet().getBaseWorksheet(), viewsheet.getViewsheet(), table,
         dataInputPaneModel.getColumnValue()));
      radioButtonAssemblyInfo.setWriteBackValue(dataInputPaneModel.isWriteBackDirectly());

      radioButtonAssemblyInfo.setScriptEnabled(vsAssemblyScriptPaneModel.scriptEnabled());
      radioButtonAssemblyInfo.setScript(vsAssemblyScriptPaneModel.expression());

      if(radioButtonAssemblyInfo.getSelectedObject() == null &&
         radioButtonAssemblyInfo.getListData() != null &&
         radioButtonAssemblyInfo.getListData().getValues() != null &&
         radioButtonAssemblyInfo.getListData().getValues().length > 0)
      {
         radioButtonAssemblyInfo.setSelectedObject(
            radioButtonAssemblyInfo.getListData().getValues()[0]);
      }

      this.vsObjectPropertyService.editObjectProperty(
         viewsheet, radioButtonAssemblyInfo, objectId, basicGeneralPaneModel.getName(), linkUri,
         principal, commandDispatcher);

      return null;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public VSTableTrapModel checkTrap(@ClusterProxyKey String runtimeId, RadioButtonPropertyDialogModel model,
                                     String objectId, Principal principal) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      RadioButtonVSAssembly radioButtonVSAssembly =
         (RadioButtonVSAssembly) rvs.getViewsheet().getAssembly(objectId);

      if(radioButtonVSAssembly == null) {
         return VSTableTrapModel.builder()
            .showTrap(false)
            .build();
      }

      VSAssemblyInfo oldAssemblyInfo =
         (VSAssemblyInfo) Tool.clone(radioButtonVSAssembly.getVSAssemblyInfo());
      RadioButtonVSAssemblyInfo newAssemblyInfo =
         (RadioButtonVSAssemblyInfo) Tool.clone(radioButtonVSAssembly.getVSAssemblyInfo());

      setListValues(newAssemblyInfo, model, rvs, principal);

      return trapService.checkTrap(rvs, oldAssemblyInfo, newAssemblyInfo);
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Map<String, String[]> getTableColumns(@ClusterProxyKey String runtimeId, String table,
                                                Principal principal) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      table = Tool.byteDecode(table);
      // a cube table is resolved from its data source without a permission check, so a cube
      // that no assembly of the viewsheet is bound to is checked before its columns are
      // listed (Bug #77462)
      queryManagerService.checkNewCubeTablesReadPermission(
         Collections.singletonList(table), VSUtil.getBoundTables(rvs.getViewsheet()), principal);
      ColumnSelection selection = vsColumnHandler.getTableColumns(rvs, table, true, principal);
      String[] columnList = new String[selection.getAttributeCount()];
      String[] descriptionList = new String[selection.getAttributeCount()];

      for(int i = 0; i < selection.getAttributeCount(); i++) {
         ColumnRef columnref = (ColumnRef) selection.getAttribute(i);
         columnList[i] = columnref.getName();
         descriptionList[i] = columnref.getDescription();
      }

      Map<String, String[]> result = new HashMap<>();
      result.put("columnlist", columnList);
      result.put("descriptionlist", descriptionList);

      return result;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public String[] getColumnRows(@ClusterProxyKey String runtimeId, String table,
                                 String column, Principal principal) throws Exception
   {
      table = Tool.byteDecode(table);
      column = Tool.byteDecode(column);
      ViewsheetService engine = viewsheetService;
      RuntimeViewsheet rvs = engine.getViewsheet(runtimeId, principal);
      Viewsheet viewsheet = rvs.getViewsheet();

      if(column.startsWith("$")) {
         String variableAssembly = column.substring(2, column.length() - 1);

         InputVSAssembly assembly = (InputVSAssembly) viewsheet.getAssembly(variableAssembly);
         InputVSAssemblyInfo assemblyInfo = (InputVSAssemblyInfo) assembly.getVSAssemblyInfo();
         String selectedColumn = null;

         if(assemblyInfo instanceof CheckBoxVSAssemblyInfo) {
            Object[] objects =  assemblyInfo.getSelectedObjects();

            if(objects.length > 0) {
               selectedColumn = assemblyInfo.getSelectedObjects()[0].toString();
            }
         }
         else {
            selectedColumn = Objects.toString(assemblyInfo.getSelectedObject(), null);
         }

         return getColumnRows(rvs, table, selectedColumn, principal);
      }

      return getColumnRows(rvs, table, column, principal);
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public DataInputController.PopupEmbeddedTable getPopupTable(@ClusterProxyKey String runtimeId,
                                                               String table, Principal principal) throws Exception
   {
      DataInputController.PopupEmbeddedTable result = new DataInputController.PopupEmbeddedTable();
      ViewsheetService engine = viewsheetService;
      RuntimeViewsheet rvs = engine.getViewsheet(runtimeId, principal);
      Viewsheet vs = rvs.getViewsheet();

      if(vs == null) {
         return result;
      }

      Worksheet ws = vs.getBaseWorksheet();

      if(ws != null && VSEventUtil.checkBaseWSPermission(
         vs, principal, engine.getAssetRepository(), ResourceAction.READ))
      {
         TableAssembly tableAssembly = (TableAssembly) ws.getAssembly(table);

         if(tableAssembly instanceof SnapshotEmbeddedTableAssembly) {
            result = new DataInputController.PopupEmbeddedTable(
               ((SnapshotEmbeddedTableAssembly)tableAssembly).getEmbeddedData(), table);
         }
         else if(tableAssembly instanceof EmbeddedTableAssembly) {
            result = new DataInputController.PopupEmbeddedTable(
               VSEventUtil.getVSEmbeddedData((EmbeddedTableAssembly) tableAssembly), table);
         }
      }

      return result;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public ColumnOptionDialogModel getColumnOptionDialogModel(@ClusterProxyKey String runtimeId, String objectId,
                                                             Integer col,Principal principal) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      Viewsheet viewsheet = rvs.getViewsheet();
      TableVSAssembly assembly = (TableVSAssembly) viewsheet.getAssembly(objectId);
      TableVSAssemblyInfo info = (TableVSAssemblyInfo) assembly.getVSAssemblyInfo();

      ColumnSelection columnSelection = info.getVisibleColumns();
      ColumnRef columnRef = (ColumnRef) columnSelection.getAttribute(col);
      ColumnOptionDialogModel model = new ColumnOptionDialogModel();
      boolean isForm = false;

      if(columnRef instanceof FormRef) {
         FormRef form = (FormRef) columnRef;
         ColumnOption columnOption = form.getOption();
         model.setInputControl(columnOption.getType());
         model.setEnableColumnEditing(columnOption.isForm());

         EditorModel editor = null;

         if(columnOption instanceof TextColumnOption) {
            TextColumnOption textColumnOption = (TextColumnOption) columnOption;
            TextEditorModel textEditorModel = new TextEditorModel();
            textEditorModel.setPattern(textColumnOption.getPattern());
            textEditorModel.setErrorMessage(textColumnOption.getMessage());
            editor = textEditorModel;
         }
         else if(columnOption instanceof DateColumnOption) {
            DateColumnOption dateColumnOption = (DateColumnOption) columnOption;
            DateEditorModel dateEditorModel = new DateEditorModel();
            dateEditorModel.setMinimum(dateColumnOption.getMin());
            dateEditorModel.setMaximum(dateColumnOption.getMax());
            dateEditorModel.setErrorMessage(dateColumnOption.getMessage());
            editor = dateEditorModel;
         }
         else if(columnOption instanceof ComboBoxColumnOption) {
            ComboBoxColumnOption comboBoxColumnOption = (ComboBoxColumnOption) columnOption;
            ListBindingInfo listBindingInfo = comboBoxColumnOption.getListBindingInfo();
            ListData listData = comboBoxColumnOption.getListData() == null ?
               new ListData() : comboBoxColumnOption.getListData();

            boolean embedded = false;
            boolean query = false;

            switch(comboBoxColumnOption.getSourceType()) {
            case ListInputVSAssembly.EMBEDDED_SOURCE:
               embedded = true;
               break;
            case ListInputVSAssembly.BOUND_SOURCE:
               query = true;
               break;
            case ListInputVSAssembly.MERGE_SOURCE:
               embedded = true;
               query = true;
               break;
            }

            SelectionListDialogModel selectionListDialogModel = new SelectionListDialogModel();
            SelectionListEditorModel selectionListEditorModel = new SelectionListEditorModel();

            List<String[]> tablesList = getInputTablesArray(rvs, principal);
            selectionListEditorModel.setTables(tablesList.get(0));
            selectionListEditorModel.setLocalizedTables(tablesList.get(1));
            selectionListEditorModel.setForm(comboBoxColumnOption.isForm());

            if(listBindingInfo != null) {
               selectionListEditorModel.setTable(listBindingInfo.getTableName());
               selectionListEditorModel.setColumn(listBindingInfo.getLabelColumn() == null ?
                                                     "" : listBindingInfo.getLabelColumn().getName());
               selectionListEditorModel.setValue(listBindingInfo.getValueColumn() == null ?
                                                    "" : listBindingInfo.getValueColumn().getName());
            }

            selectionListDialogModel.setSelectionListEditorModel(selectionListEditorModel);
            VariableListDialogModel variableListDialogModel = new VariableListDialogModel();
            variableListDialogModel.setLabels(listData.getLabels());

            String dtype = listData.getDataType();
            List<String> values = new ArrayList<>();

            for(Object val : listData.getValues()) {
               String valueString = val == null ? null : Tool.getDataString(val, dtype);
               values.add(valueString);
            }

            variableListDialogModel.setValues(values.toArray(new String[0]));
            variableListDialogModel.setDataType(listData.getDataType());

            ComboBoxEditorModel comboBoxEditorModel = new ComboBoxEditorModel();
            comboBoxEditorModel.setEmbedded(embedded);
            comboBoxEditorModel.setQuery(query);
            comboBoxEditorModel.setCalendar(false);
            comboBoxEditorModel.setDataType(comboBoxColumnOption.getDataType());
            comboBoxEditorModel.setSelectionListDialogModel(selectionListDialogModel);
            comboBoxEditorModel.setValid(true);
            comboBoxEditorModel.setVariableListDialogModel(variableListDialogModel);

            editor = comboBoxEditorModel;
         }
         else if(columnOption instanceof FloatColumnOption) {
            FloatColumnOption floatColumnOption = (FloatColumnOption) columnOption;
            FloatEditorModel floatEditorModel = new FloatEditorModel();
            Float min = floatColumnOption.getMin() == null ?
               null : Float.parseFloat(floatColumnOption.getMin());
            Float max = floatColumnOption.getMax() == null ?
               null : Float.parseFloat(floatColumnOption.getMax());
            floatEditorModel.setMinimum(min);
            floatEditorModel.setMaximum(max);
            floatEditorModel.setErrorMessage(floatColumnOption.getMessage());
            editor = floatEditorModel;
         }
         else if(columnOption instanceof IntegerColumnOption) {
            IntegerColumnOption integerColumnOption = (IntegerColumnOption) columnOption;
            IntegerEditorModel integerEditorModel = new IntegerEditorModel();
            Integer min = integerColumnOption.getMin() == Integer.MIN_VALUE ?
               null : integerColumnOption.getMin();
            Integer max = integerColumnOption.getMax() == Integer.MAX_VALUE ?
               null : integerColumnOption.getMax();
            integerEditorModel.setMinimum(min);
            integerEditorModel.setMaximum(max);
            integerEditorModel.setErrorMessage(integerColumnOption.getMessage());
            editor = integerEditorModel;
         }

         model.setEditor(editor);
         isForm = columnOption.isForm();
      }

      SelectionListDialogModel selectionListDialogModel = new SelectionListDialogModel();
      SelectionListEditorModel selectionListEditorModel = new SelectionListEditorModel();

      List<String[]> tablesList = getInputTablesArray(rvs, principal);
      selectionListEditorModel.setTables(tablesList.get(0));
      selectionListEditorModel.setLocalizedTables(tablesList.get(1));

      selectionListEditorModel.setTable(null);
      selectionListEditorModel.setColumn(null);
      selectionListEditorModel.setForm(isForm);
      selectionListEditorModel.setValue(null);

      selectionListDialogModel.setSelectionListEditorModel(selectionListEditorModel);

      VariableListDialogModel variableListDialogModel = new VariableListDialogModel();
      variableListDialogModel.setLabels(new String[0]);
      variableListDialogModel.setValues(new String[0]);
      variableListDialogModel.setDataType(columnRef.getDataType());

      ComboBoxEditorModel comboBoxBlankEditorModel = new ComboBoxEditorModel();
      comboBoxBlankEditorModel.setEmbedded(false);
      comboBoxBlankEditorModel.setQuery(false);
      comboBoxBlankEditorModel.setCalendar(false);
      comboBoxBlankEditorModel.setDataType(columnRef.getDataType());
      comboBoxBlankEditorModel.setSelectionListDialogModel(selectionListDialogModel);
      comboBoxBlankEditorModel.setValid(true);
      comboBoxBlankEditorModel.setVariableListDialogModel(variableListDialogModel);

      model.setComboBoxBlankEditor(comboBoxBlankEditorModel);

      return model;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void setColumnOptionDialogModel(@ClusterProxyKey String vsId, String objectId, int col,
                                          ColumnOptionDialogModel model, Principal principal,
                                          CommandDispatcher dispatcher, String linkUri) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(vsId, principal);
      Viewsheet viewsheet = rvs.getViewsheet();
      TableVSAssembly assembly = (TableVSAssembly) viewsheet.getAssembly(objectId);
      TableVSAssemblyInfo info = (TableVSAssemblyInfo) assembly.getVSAssemblyInfo();

      ColumnSelection cols = info.getColumnSelection();
      col = ComposerVSTableController.getBindingColIndex(cols, col);
      ColumnRef columnRef = (ColumnRef) cols.getAttribute(col);

      FormRef formRef;

      if(columnRef instanceof FormRef) {
         formRef = (FormRef) columnRef;
      }
      else {
         formRef = FormRef.toFormRef(columnRef);
      }

      if(model.isEnableColumnEditing()) {
         String type = model.getInputControl();

         if(ColumnOption.TEXT.equals(type)) {
            TextEditorModel columnOptionModel = (TextEditorModel) model.getEditor();
            TextColumnOption textColumnOption = new TextColumnOption(
               columnOptionModel.getPattern(), columnOptionModel.getErrorMessage(), true);
            formRef.setOption(textColumnOption);
         }
         else if(ColumnOption.BOOLEAN.equals(type)) {
            BooleanColumnOption booleanColumnOption = new BooleanColumnOption(true);
            formRef.setOption(booleanColumnOption);
         }
         else if(ColumnOption.INTEGER.equals(type)) {
            IntegerEditorModel columnOptionModel = (IntegerEditorModel) model.getEditor();
            IntegerColumnOption integerColumnOption = new IntegerColumnOption(
               columnOptionModel.getMaximum(), columnOptionModel.getMinimum(),
               columnOptionModel.getErrorMessage(), true);
            formRef.setOption(integerColumnOption);
         }
         else if(ColumnOption.FLOAT.equals(type)) {
            FloatEditorModel columnOptionModel = (FloatEditorModel) model.getEditor();
            String max = columnOptionModel.getMaximum() == null ?
               null : columnOptionModel.getMaximum() + "";
            String min = columnOptionModel.getMinimum() == null ?
               null : columnOptionModel.getMinimum() + "";
            FloatColumnOption floatColumnOption = new FloatColumnOption(
               max, min, columnOptionModel.getErrorMessage(), true);
            formRef.setOption(floatColumnOption);
         }
         else if(ColumnOption.DATE.equals(type)) {
            DateEditorModel columnOptionModel = (DateEditorModel) model.getEditor();
            DateColumnOption dateColumnOption = new DateColumnOption(
               columnOptionModel.getMaximum(), columnOptionModel.getMinimum(),
               columnOptionModel.getErrorMessage(), true);
            formRef.setOption(dateColumnOption);
         }
         else if(ColumnOption.COMBOBOX.equals(type)) {
            ComboBoxEditorModel editorModel = (ComboBoxEditorModel) model.getEditor();

            int sourceType = 0;

            if(editorModel.isEmbedded() && editorModel.isQuery()) {
               sourceType = ListInputVSAssembly.MERGE_SOURCE;
            }
            else if(editorModel.isEmbedded()) {
               sourceType = ListInputVSAssembly.EMBEDDED_SOURCE;
            }
            else if(editorModel.isQuery()) {
               sourceType = ListInputVSAssembly.BOUND_SOURCE;
            }

            ComboBoxColumnOption comboBoxColumnOption = new ComboBoxColumnOption(
               sourceType, editorModel.getDataType(), null, true);

            SelectionListEditorModel selectionListEditorModel =
               editorModel.getSelectionListDialogModel().getSelectionListEditorModel();

            if(editorModel.isEmbedded()) {
               VariableListDialogModel variableListDialogModel =
                  editorModel.getVariableListDialogModel();

               String dtype = variableListDialogModel.getDataType();
               List<Object> values = new ArrayList<>();

               for(String val : variableListDialogModel.getValues()) {
                  values.add(val == null ? null : Tool.getData(dtype, val, true));
               }

               ListData listData = new ListData();
               listData.setDataType(variableListDialogModel.getDataType());
               listData.setDataType(dtype);
               String[] labels = variableListDialogModel.getLabels();

               // a list given as values only is still a closed list: the labels default to the
               // typed values, the same as a list the dialog sends with one label per value
               if(labels.length == 0 && values.size() > 0) {
                  labels = new String[values.size()];

                  for(int i = 0; i < labels.length; i++) {
                     String text = variableListDialogModel.getValues()[i];
                     labels[i] = "__null__".equals(text) ? null : text;
                  }
               }

               listData.setLabels(labels);
               listData.setValues(values.toArray());
               comboBoxColumnOption.setListData(listData);
            }

            if(editorModel.isQuery()) {
               ListBindingInfo obinding =
                  formRef.getOption() instanceof ComboBoxColumnOption option ?
                     option.getListBindingInfo() : null;
               checkNewListTable(selectionListEditorModel.getTable(), obinding, principal);
               ListBindingInfo listBindingInfo = new ListBindingInfo();
               listBindingInfo.setTableName(selectionListEditorModel.getTable());
               listBindingInfo = updateBindingInfo(listBindingInfo, selectionListEditorModel.getColumn(),
                                                   selectionListEditorModel.getValue(), rvs, principal);
               comboBoxColumnOption.setListBindingInfo(listBindingInfo);
            }

            formRef.setOption(comboBoxColumnOption);
         }
      }
      else {
         TextColumnOption text = new TextColumnOption();
         formRef.setOption(text);
      }

      cols.setAttribute(col, formRef);

      // a runtime execute restores a combo box list from the cached entry of the previous one
      final int optionCol = col;
      rvs.getViewsheetSandbox().ifPresent(
         box -> box.resetFormOptionData(assembly.getAbsoluteName(), optionCol));

      int hint = VSAssembly.OUTPUT_DATA_CHANGED;
      this.coreLifecycleService
         .execute(rvs, assembly.getAbsoluteName(), linkUri, hint, dispatcher);

      return null;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public ComboboxPropertyDialogModel getComboboxPropertyDialogModel(@ClusterProxyKey String runtimeId,
                                                                     String objectId, Principal principal) throws Exception
   {
      RuntimeViewsheet rvs;
      Viewsheet vs;
      ComboBoxVSAssembly comboBoxAssembly;
      ComboBoxVSAssemblyInfo comboBoxAssemblyInfo;

      try {
         rvs = viewsheetService.getViewsheet(runtimeId, principal);
         vs = rvs.getViewsheet();
         comboBoxAssembly = (ComboBoxVSAssembly) vs.getAssembly(objectId);
         comboBoxAssemblyInfo = (ComboBoxVSAssemblyInfo) comboBoxAssembly.getVSAssemblyInfo();
      }
      catch(Exception e) {
         throw e;
      }

      ComboboxPropertyDialogModel result = new ComboboxPropertyDialogModel();
      ComboboxGeneralPaneModel comboboxGeneralPaneModel =
         result.getComboboxGeneralPaneModel();
      GeneralPropPaneModel generalPropPaneModel =
         comboboxGeneralPaneModel.getGeneralPropPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel =
         generalPropPaneModel.getBasicGeneralPaneModel();
      ListValuesPaneModel listValuesPaneModel =
         comboboxGeneralPaneModel.getListValuesPaneModel();
      SizePositionPaneModel sizePositionPaneModel =
         comboboxGeneralPaneModel.getSizePositionPaneModel();
      ComboBoxEditorModel comboBoxEditorModel =
         listValuesPaneModel.getComboBoxEditorModel();
      SelectionListDialogModel selectionListDialogModel =
         comboBoxEditorModel.getSelectionListDialogModel();
      SelectionListEditorModel selectionListEditorModel =
         selectionListDialogModel.getSelectionListEditorModel();
      VariableListDialogModel variableListDialogModel =
         comboBoxEditorModel.getVariableListDialogModel();
      DataInputPaneModel dataInputPaneModel = result.getDataInputPaneModel();
      InputLabelPaneModel inputLabelPaneModel = result.getInputLabelPaneModel();
      VSAssemblyScriptPaneModel.Builder vsAssemblyScriptPaneModel =
         VSAssemblyScriptPaneModel.builder();

      generalPropPaneModel.setShowEnabledGroup(true);
      generalPropPaneModel.setEnabled(comboBoxAssemblyInfo.getEnabledValue());
      generalPropPaneModel.setShowSubmitCheckbox(true);
      generalPropPaneModel.setSubmitOnChange(
         Boolean.valueOf(comboBoxAssemblyInfo.getSubmitOnChangeValue()));

      basicGeneralPaneModel.setName(comboBoxAssemblyInfo.getAbsoluteName());
      basicGeneralPaneModel.setPrimary(comboBoxAssemblyInfo.isPrimary());
      basicGeneralPaneModel.setVisible(comboBoxAssemblyInfo.getVisibleValue());
      basicGeneralPaneModel.setShowEditableCheckbox(true);
      basicGeneralPaneModel.setEditable(comboBoxAssemblyInfo.isTextEditable());
      basicGeneralPaneModel.setObjectNames(this.vsObjectPropertyService.getObjectNames(
         vs, comboBoxAssemblyInfo.getAbsoluteName()));
      basicGeneralPaneModel.setRefresh("true".equals(comboBoxAssemblyInfo.getRefreshValue()));

      listValuesPaneModel.setSortType(comboBoxAssemblyInfo.getSortTypeValue());
      listValuesPaneModel.setEmbeddedDataDown(
         comboBoxAssemblyInfo.isEmbeddedDataDownValue());

      Point pos = dialogService.getAssemblyPosition(comboBoxAssemblyInfo, vs);
      Dimension size = dialogService.getAssemblySize(comboBoxAssemblyInfo, vs);

      sizePositionPaneModel.setPositions(pos, size);
      VSDialogService.readSizeFollowsDensity(comboBoxAssemblyInfo, sizePositionPaneModel, true);
      sizePositionPaneModel.setContainer(comboBoxAssembly.getContainer() != null);

      String minDate = comboBoxAssemblyInfo.getMinDateValue();
      String maxDate = comboBoxAssemblyInfo.getMaxDateValue();
      minDate = minDate == null ? "" : minDate;
      maxDate = maxDate == null ? "" : maxDate;

      ListData listData = comboBoxAssemblyInfo.getListData() == null ?
         new ListData() : comboBoxAssemblyInfo.getListData();
      comboBoxEditorModel.setDataType(comboBoxAssemblyInfo.getDataType());
      comboBoxEditorModel.setCalendar(comboBoxAssemblyInfo.isCalendar());
      comboBoxEditorModel.setServerTZ(comboBoxAssemblyInfo.isServerTimeZone());
      comboBoxEditorModel.setMinDate(minDate);
      comboBoxEditorModel.setMaxDate(maxDate);
      comboBoxEditorModel.setDefaultValue(comboBoxAssemblyInfo.getDefaultValue());

      switch(comboBoxAssemblyInfo.getSourceType()) {
      case ListInputVSAssembly.EMBEDDED_SOURCE:
         comboBoxEditorModel.setEmbedded(true);
         break;
      case ListInputVSAssembly.BOUND_SOURCE:
         comboBoxEditorModel.setQuery(true);
         break;
      case ListInputVSAssembly.MERGE_SOURCE:
         comboBoxEditorModel.setEmbedded(true);
         comboBoxEditorModel.setQuery(true);
         break;
      }

      List<String> values = new ArrayList<>();
      String dtype = comboBoxAssemblyInfo.getEmbeddedDataType();

      for(Object val : listData.getValues()) {
         String valueString = val == null ? null : Tool.getDataString(val, dtype);
         values.add(valueString);
      }

      variableListDialogModel.setDataType(dtype);
      variableListDialogModel.setLabels(listData.getLabels());
      variableListDialogModel.setValues(values.toArray(new String[0]));

      ListBindingInfo listBindingInfo = comboBoxAssemblyInfo.getListBindingInfo();
      List<String[]> tablesList = getInputTablesArray(rvs, principal);
      selectionListEditorModel.setTables(tablesList.get(0));
      selectionListEditorModel.setLocalizedTables(tablesList.get(1));
      selectionListEditorModel.setLTablesDescription(tablesList.get(2));
      selectionListEditorModel.setForm(comboBoxAssemblyInfo.isForm());

      if(listBindingInfo != null) {
         selectionListEditorModel.setTable(listBindingInfo.getTableName());
         selectionListEditorModel.setColumn(
            listBindingInfo.getLabelColumn() == null ?
               "" : listBindingInfo.getLabelColumn().getName());
         selectionListEditorModel.setValue(
            listBindingInfo.getValueColumn() == null ?
               "" : listBindingInfo.getValueColumn().getName());
         selectionListEditorModel.setDataType(listBindingInfo.getDataType());
      }

      getTableName(comboBoxAssemblyInfo, dataInputPaneModel);
      dataInputPaneModel.setColumnValue(comboBoxAssemblyInfo.getColumnValue());
      dataInputPaneModel.setRowValue(comboBoxAssemblyInfo.getRowValue());
      dataInputPaneModel.setTargetTree(getInputTablesTree(rvs, false, principal));
      dataInputPaneModel.setWriteBackDirectly(comboBoxAssemblyInfo.getWriteBackValue());
      dataInputPaneModel.setQueryDateFormat(comboBoxAssemblyInfo.isQueryDateFormat());
      dataInputPaneModel.setDateFormatPattern(comboBoxAssemblyInfo.getDateFormatPattern());

      vsAssemblyScriptPaneModel.scriptEnabled(comboBoxAssemblyInfo.isScriptEnabled());
      vsAssemblyScriptPaneModel.expression(comboBoxAssemblyInfo.getScript() == null ?
                                              "" : comboBoxAssemblyInfo.getScript());
      result.setVsAssemblyScriptPaneModel(vsAssemblyScriptPaneModel.build());


      LabelInfo labelInfo = comboBoxAssemblyInfo.getLabelInfo();

      inputLabelPaneModel.setLabelText(labelInfo.getLabelTextValue());
      inputLabelPaneModel.setLabelGap(labelInfo.getLabelGapValue());
      inputLabelPaneModel.setLabelPosition(labelInfo.getLabelPositionValue());
      inputLabelPaneModel.setShowLabel(labelInfo.getLabelVisibleValue());

      return result;
   }


   private void setListValues(RadioButtonVSAssemblyInfo assemblyInfo, RadioButtonPropertyDialogModel model,
                              RuntimeViewsheet rvs, Principal principal) throws Exception
   {
      RadioButtonGeneralPaneModel radioButtonGeneralPaneModel = model.getRadioButtonGeneralPaneModel();
      ListValuesPaneModel listValuesPaneModel = radioButtonGeneralPaneModel.getListValuesPaneModel();
      ComboBoxEditorModel radioButtonEditorModel = listValuesPaneModel.getComboBoxEditorModel();
      VariableListDialogModel variableListDialogModel = radioButtonEditorModel.getVariableListDialogModel();
      SelectionListDialogModel selectionListDialogModel = radioButtonEditorModel.getSelectionListDialogModel();
      SelectionListEditorModel selectionListEditorModel = selectionListDialogModel.getSelectionListEditorModel();

      assemblyInfo.setSortTypeValue(listValuesPaneModel.getSortType());
      assemblyInfo.setEmbeddedDataDownValue(listValuesPaneModel.isEmbeddedDataDown());

      ListData listData = new ListData();
      assemblyInfo.setDataType(radioButtonEditorModel.getDataType());

      if(radioButtonEditorModel.isEmbedded()) {
         if(radioButtonEditorModel.isQuery()) {
            assemblyInfo.setSourceType(ListInputVSAssembly.MERGE_SOURCE);
         }
         else {
            assemblyInfo.setSourceType(ListInputVSAssembly.EMBEDDED_SOURCE);
         }
      }
      else if(radioButtonEditorModel.isQuery()) {
         assemblyInfo.setSourceType(ListInputVSAssembly.BOUND_SOURCE);
      }
      else {
         assemblyInfo.setSourceType(ListInputVSAssembly.NONE_SOURCE);
      }

      String dtype = variableListDialogModel.getDataType();
      List<Object> values = new ArrayList<>();

      for(String val : variableListDialogModel.getValues()) {
         values.add(val == null ? null : Tool.getData(dtype, val, true));
      }

      listData.setDataType(dtype);
      listData.setLabels(variableListDialogModel.getLabels());
      listData.setValues(values.toArray());
      assemblyInfo.setListData(listData);

      assemblyInfo.setForm(selectionListEditorModel.isForm());
      checkNewListTable(selectionListEditorModel.getTable(), assemblyInfo.getListBindingInfo(),
                        principal);
      ListBindingInfo listBindingInfo = new ListBindingInfo();
      listBindingInfo.setTableName(selectionListEditorModel.getTable());
      listBindingInfo = updateBindingInfo(listBindingInfo, selectionListEditorModel.getColumn(),
                                          selectionListEditorModel.getValue(), rvs, principal);
      assemblyInfo.setListBindingInfo(listBindingInfo);
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void setComboboxPropertyDialogModel(@ClusterProxyKey String vsId, String objectId,
                                              ComboboxPropertyDialogModel value, String linkUri,
                                              Principal principal, CommandDispatcher commandDispatcher) throws Exception
   {
      RuntimeViewsheet viewsheet;
      ComboBoxVSAssemblyInfo comboBoxAssemblyInfo;

      try {
         ViewsheetService engine = viewsheetService;
         viewsheet = engine.getViewsheet(vsId, principal);
         ComboBoxVSAssembly comboBoxAssembly =
            (ComboBoxVSAssembly) viewsheet.getViewsheet().getAssembly(objectId);
         comboBoxAssemblyInfo =
            (ComboBoxVSAssemblyInfo) Tool.clone(comboBoxAssembly.getVSAssemblyInfo());
      }
      catch(Exception e) {
         throw e;
      }

      ComboboxGeneralPaneModel comboboxGeneralPaneModel = value.getComboboxGeneralPaneModel();
      GeneralPropPaneModel generalPropPaneModel = comboboxGeneralPaneModel.getGeneralPropPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel = generalPropPaneModel.getBasicGeneralPaneModel();
      SizePositionPaneModel sizePositionPaneModel =
         comboboxGeneralPaneModel.getSizePositionPaneModel();
      DataInputPaneModel dataInputPaneModel = value.getDataInputPaneModel();
      InputLabelPaneModel inputLabelPaneModel = value.getInputLabelPaneModel();
      VSAssemblyScriptPaneModel vsAssemblyScriptPaneModel = value.getVsAssemblyScriptPaneModel();

      comboBoxAssemblyInfo.setEnabledValue(generalPropPaneModel.getEnabled());
      comboBoxAssemblyInfo.setSubmitOnChangeValue(generalPropPaneModel.isSubmitOnChange() + "");

      comboBoxAssemblyInfo.setPrimary(basicGeneralPaneModel.isPrimary());
      comboBoxAssemblyInfo.setVisibleValue(basicGeneralPaneModel.getVisible());
      comboBoxAssemblyInfo.setTextEditable(basicGeneralPaneModel.isEditable());

      ListValuesPaneModel listValuesPaneModel =
         comboboxGeneralPaneModel.getListValuesPaneModel();
      ComboBoxEditorModel comboBoxEditorModel = listValuesPaneModel.getComboBoxEditorModel();
      int width = getWidth(comboBoxEditorModel.getDataType(), sizePositionPaneModel.getWidth(),
                           comboBoxAssemblyInfo.getDataType());
      sizePositionPaneModel.setWidth(width);
      dialogService.setAssemblySizeFollowingDensity(
         comboBoxAssemblyInfo, sizePositionPaneModel, viewsheet.getViewsheet());
      dialogService.setAssemblyPosition(comboBoxAssemblyInfo, sizePositionPaneModel);

      setListValues(comboBoxAssemblyInfo, value, viewsheet, principal);

      // TODO validate column/row variable/expression type
      String table = resolveInputTableBinding(viewsheet.getViewsheet().getBaseWorksheet(),
         viewsheet.getViewsheet(), dataInputPaneModel.getTable(),
         dataInputPaneModel.getColumnValue());
      comboBoxAssemblyInfo.setTableName(table == null ? "" : table);
      comboBoxAssemblyInfo.setColumnValue(dataInputPaneModel.getColumnValue());
      comboBoxAssemblyInfo.setRowValue(dataInputPaneModel.getRowValue());
      comboBoxAssemblyInfo.setVariable(
         table != null && table.startsWith("$(") && table.endsWith(")"));
      comboBoxAssemblyInfo.setWriteBackValue(dataInputPaneModel.isWriteBackDirectly());
      comboBoxAssemblyInfo.setRefreshValue(basicGeneralPaneModel.isRefresh() + "");

      LabelInfo labelInfo = comboBoxAssemblyInfo.getLabelInfo();
      labelInfo.setLabelTextValue(inputLabelPaneModel.getLabelText());
      labelInfo.setLabelGapValue(inputLabelPaneModel.getLabelGap());
      labelInfo.setLabelPositionValue(inputLabelPaneModel.getLabelPosition());
      labelInfo.setLabelVisibleValue(inputLabelPaneModel.isShowLabel() + "");
      comboBoxAssemblyInfo.setQueryDateFormat(dataInputPaneModel.isQueryDateFormat());

      String dateFormatPattern = dataInputPaneModel.getDateFormatPattern();
      boolean validPattern = false;

      if(dateFormatPattern != null && !dateFormatPattern.isEmpty()) {
         try {
            DateTimeFormatter.ofPattern(dateFormatPattern);
            validPattern = true;
         }
         catch(IllegalArgumentException e) {
            // fall through to use default
         }
      }

      comboBoxAssemblyInfo.setDateFormatPattern(validPattern ? dateFormatPattern : "yyyy-MM-dd");

      comboBoxAssemblyInfo.setScriptEnabled(vsAssemblyScriptPaneModel.scriptEnabled());
      comboBoxAssemblyInfo.setScript(vsAssemblyScriptPaneModel.expression());

      this.vsObjectPropertyService.editObjectProperty(
         viewsheet, comboBoxAssemblyInfo, objectId, basicGeneralPaneModel.getName(), linkUri,
         principal, commandDispatcher);

      return null;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public VSTableTrapModel checkTrap(@ClusterProxyKey String runtimeId, ComboboxPropertyDialogModel model,
                                     String objectId, Principal principal) throws Exception
   {
      RuntimeViewsheet viewsheet = viewsheetService.getViewsheet(runtimeId, principal);
      ComboBoxVSAssembly comboBoxVSAssembly =
         (ComboBoxVSAssembly) viewsheet.getViewsheet().getAssembly(objectId);

      if(comboBoxVSAssembly == null) {
         return VSTableTrapModel.builder()
            .showTrap(false)
            .build();
      }

      VSAssemblyInfo oldAssemblyInfo =
         (VSAssemblyInfo) Tool.clone(comboBoxVSAssembly.getVSAssemblyInfo());
      ComboBoxVSAssemblyInfo newAssemblyInfo =
         (ComboBoxVSAssemblyInfo) Tool.clone(comboBoxVSAssembly.getVSAssemblyInfo());

      setListValues(newAssemblyInfo, model, viewsheet, principal);

      return trapService.checkTrap(viewsheet, oldAssemblyInfo, newAssemblyInfo);
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public ComboBoxDefaultValueListModel[] getComboBoxList(@ClusterProxyKey String runtimeId, String objectId,
                                                          int sortType, boolean embeddedDataDown,
                                                          ComboBoxEditorModel model, Principal principal) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId,principal);
      Optional<ViewsheetSandbox> vsBox = rvs.getViewsheetSandbox();

      if(vsBox.isEmpty()) {
         return null;
      }

      ComboBoxVSAssembly comboBoxVSAssembly = (ComboBoxVSAssembly) vsBox.get().getViewsheet().getAssembly(objectId);
      ComboBoxVSAssembly cassembly = (ComboBoxVSAssembly) comboBoxVSAssembly.clone();
      cassembly.getInfo().setName(VSWizardConstants.TEMP_ASSEMBLY_PREFIX + cassembly.getName());

      try {
         SelectionListEditorModel selectionListEditorModel = model.getSelectionListDialogModel().getSelectionListEditorModel();

         if(model.isQuery()) {
            checkNewListTable(selectionListEditorModel.getTable(),
                              comboBoxVSAssembly.getListBindingInfo(), principal);
            ListBindingInfo listBindingInfo = new ListBindingInfo();
            listBindingInfo.setTableName(selectionListEditorModel.getTable());
            listBindingInfo = updateBindingInfo(listBindingInfo, selectionListEditorModel.getColumn(),
                                                selectionListEditorModel.getValue(), rvs, principal);
            cassembly.setListBindingInfo(listBindingInfo);
         }
         else {
            cassembly.setListBindingInfo(null);
         }

         if(model.isEmbedded()) {
            if(model.isQuery()) {
               cassembly.setSourceType(ListInputVSAssembly.MERGE_SOURCE);
            }
            else {
               cassembly.setSourceType(ListInputVSAssembly.EMBEDDED_SOURCE);
            }
         }
         else if(model.isQuery()) {
            cassembly.setSourceType(ListInputVSAssembly.BOUND_SOURCE);
         }
         else {
            cassembly.setSourceType(ListInputVSAssembly.NONE_SOURCE);
         }

         vsBox.get().getViewsheet().addAssembly(cassembly);
         InputVSAQuery inputVSAQuery = new InputVSAQuery(vsBox.get(), cassembly.getName());
         VariableListDialogModel variableListDialogModel = model.getVariableListDialogModel();
         ListData data = new ListData();
         String dtype = variableListDialogModel.getDataType();
         cassembly.setDataType(dtype);
         List<Object> values = new ArrayList<>();

         for(String val : variableListDialogModel.getValues()) {
            values.add(val == null ? null : Tool.getData(dtype, val, true));
         }

         data.setDataType(dtype);
         data.setLabels(variableListDialogModel.getLabels());
         data.setValues(values.toArray());
         cassembly.setListData(data);

         if(inputVSAQuery.getData() instanceof ListData) {
            data = (ListData) inputVSAQuery.getData();
            ComboBoxDefaultValueListModel[] comboDefaultValueListModel =
               new ComboBoxDefaultValueListModel[data.getValues().length];
            cassembly.setSortType(sortType);
            cassembly.setEmbeddedDataDown(embeddedDataDown);
            cassembly.setValues(data.getValues());
            inputVSAQuery.refreshView(data);
            String[] stringLabel = data.getLabels();
            String[] formatValue = new String[data.getValues().length];

            for(int i = 0; i < formatValue.length; i++) {
               formatValue[i] = String.valueOf(data.getValues()[i]);
            }

            data.setBinding(true);
            data.setLabels(formatValue);
            cassembly.setSortType(XConstants.SORT_NONE);
            cassembly.setSourceType(ListInputVSAssembly.NONE_SOURCE);
            inputVSAQuery.refreshView(data);

            for(int i = 0; i < comboDefaultValueListModel.length; i++) {
               stringLabel[i] = Tool.isEmptyString(stringLabel[i]) ? "" : stringLabel[i];
               ComboBoxDefaultValueListModel comboBoxDefaultValueListModel =
                  new ComboBoxDefaultValueListModel(stringLabel[i], data.getLabels()[i], Tool.toString(cassembly.getValues()[i]));
               comboDefaultValueListModel[i] = comboBoxDefaultValueListModel;
            }

            return comboDefaultValueListModel;
         }
      }
      finally {
         vsBox.get().getViewsheet().removeAssembly(cassembly);
      }

      return null;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public SpinnerPropertyDialogModel getSpinnerPropertyDialogModel(@ClusterProxyKey String runtimeId,
                                                                   String objectId, Principal principal) throws Exception
   {
      RuntimeViewsheet rvs;
      Viewsheet vs;
      SpinnerVSAssembly spinnerAssembly;
      SpinnerVSAssemblyInfo spinnerAssemblyInfo;

      try {
         rvs = viewsheetService.getViewsheet(runtimeId, principal);
         vs = rvs.getViewsheet();
         spinnerAssembly = (SpinnerVSAssembly) vs.getAssembly(objectId);
         spinnerAssemblyInfo = (SpinnerVSAssemblyInfo) spinnerAssembly.getVSAssemblyInfo();
      }
      catch(Exception e) {
         throw e;
      }

      SpinnerPropertyDialogModel result = new SpinnerPropertyDialogModel();
      SpinnerGeneralPaneModel spinnerGeneralPaneModel = result.getSpinnerGeneralPaneModel();
      NumericRangePaneModel numericRangePaneModel = spinnerGeneralPaneModel.getNumericRangePaneModel();
      GeneralPropPaneModel generalPropPaneModel = spinnerGeneralPaneModel.getGeneralPropPaneModel();
      SizePositionPaneModel sizePositionPaneModel =
         spinnerGeneralPaneModel.getSizePositionPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel = generalPropPaneModel.getBasicGeneralPaneModel();
      DataInputPaneModel dataInputPaneModel = result.getDataInputPaneModel();
      InputLabelPaneModel inputLabelPaneModel = result.getInputLabelPaneModel();
      VSAssemblyScriptPaneModel.Builder vsAssemblyScriptPaneModel = VSAssemblyScriptPaneModel.builder();

      numericRangePaneModel.setMinimum(spinnerAssemblyInfo.getMinValue());
      numericRangePaneModel.setMaximum(spinnerAssemblyInfo.getMaxValue());
      numericRangePaneModel.setIncrement(spinnerAssemblyInfo.getIncrementValue());

      generalPropPaneModel.setShowEnabledGroup(true);
      generalPropPaneModel.setEnabled(spinnerAssemblyInfo.getEnabledValue());
      generalPropPaneModel.setShowSubmitCheckbox(true);
      generalPropPaneModel.setSubmitOnChange(Boolean.valueOf(spinnerAssemblyInfo.getSubmitOnChangeValue()));

      Point pos = dialogService.getAssemblyPosition(spinnerAssemblyInfo, vs);
      Dimension size = dialogService.getAssemblySize(spinnerAssemblyInfo, vs);

      sizePositionPaneModel.setPositions(pos, size);
      VSDialogService.readSizeFollowsDensity(spinnerAssemblyInfo, sizePositionPaneModel, true);
      sizePositionPaneModel.setContainer(spinnerAssembly.getContainer() != null);

      basicGeneralPaneModel.setName(spinnerAssemblyInfo.getAbsoluteName());
      basicGeneralPaneModel.setPrimary(spinnerAssemblyInfo.isPrimary());
      basicGeneralPaneModel.setVisible(spinnerAssemblyInfo.getVisibleValue());
      basicGeneralPaneModel.setObjectNames(
         this.vsObjectPropertyService.getObjectNames(vs, spinnerAssemblyInfo.getAbsoluteName()));
      basicGeneralPaneModel.setRefresh(spinnerAssemblyInfo.isRefresh());

      getTableName(spinnerAssemblyInfo, dataInputPaneModel);
      dataInputPaneModel.setColumnValue(spinnerAssemblyInfo.getColumnValue());
      dataInputPaneModel.setRowValue(spinnerAssemblyInfo.getRowValue());
      dataInputPaneModel.setTargetTree(getInputTablesTree(rvs, false, principal));
      dataInputPaneModel.setWriteBackDirectly(spinnerAssemblyInfo.getWriteBackValue());

      LabelInfo labelInfo = spinnerAssemblyInfo.getLabelInfo();

      inputLabelPaneModel.setLabelText(labelInfo.getLabelTextValue());
      inputLabelPaneModel.setLabelGap(labelInfo.getLabelGapValue());
      inputLabelPaneModel.setLabelPosition(labelInfo.getLabelPositionValue());
      inputLabelPaneModel.setShowLabel(labelInfo.getLabelVisibleValue());

      vsAssemblyScriptPaneModel.scriptEnabled(spinnerAssemblyInfo.isScriptEnabled());
      vsAssemblyScriptPaneModel.expression(spinnerAssemblyInfo.getScript() == null ?
                                              "" : spinnerAssemblyInfo.getScript());
      result.setVsAssemblyScriptPaneModel(vsAssemblyScriptPaneModel.build());

      return result;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void setSpinnerPropertyDialogModel(@ClusterProxyKey String vsId, String objectId,
                                             SpinnerPropertyDialogModel value, String linkUri,
                                             Principal principal, CommandDispatcher commandDispatcher) throws Exception
   {
      RuntimeViewsheet viewsheet;
      SpinnerVSAssemblyInfo spinnerAssemblyInfo;

      try {
         viewsheet = viewsheetService.getViewsheet(vsId, principal);
         SpinnerVSAssembly spinnerAssembly = (SpinnerVSAssembly) viewsheet.getViewsheet().getAssembly(objectId);
         spinnerAssemblyInfo = (SpinnerVSAssemblyInfo) Tool.clone(spinnerAssembly.getVSAssemblyInfo());
      }
      catch(Exception e) {
         throw e;
      }

      SpinnerGeneralPaneModel spinnerGeneralPaneModel = value.getSpinnerGeneralPaneModel();
      NumericRangePaneModel numericRangePaneModel = spinnerGeneralPaneModel.getNumericRangePaneModel();
      GeneralPropPaneModel generalPropPaneModel = spinnerGeneralPaneModel.getGeneralPropPaneModel();
      SizePositionPaneModel sizePositionPaneModel =
         spinnerGeneralPaneModel.getSizePositionPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel = generalPropPaneModel.getBasicGeneralPaneModel();
      DataInputPaneModel dataInputPaneModel = value.getDataInputPaneModel();
      InputLabelPaneModel inputLabelPaneModel = value.getInputLabelPaneModel();
      VSAssemblyScriptPaneModel vsAssemblyScriptPaneModel = value.getVsAssemblyScriptPaneModel();

      spinnerAssemblyInfo.setEnabledValue(generalPropPaneModel.getEnabled());
      spinnerAssemblyInfo.setSubmitOnChangeValue(generalPropPaneModel.isSubmitOnChange() + "");
      spinnerAssemblyInfo.setRefreshValue(basicGeneralPaneModel.isRefresh() + "");

      dialogService.setAssemblySizeFollowingDensity(
         spinnerAssemblyInfo, sizePositionPaneModel, viewsheet.getViewsheet());
      dialogService.setAssemblyPosition(spinnerAssemblyInfo, sizePositionPaneModel);

      spinnerAssemblyInfo.setMinValue(numericRangePaneModel.getMinimum());
      spinnerAssemblyInfo.setMaxValue(numericRangePaneModel.getMaximum());

      // a script or variable bound written just above has no runtime value yet, and getMin()/
      // getMax() then report the 0/100 fallback instead of the bound, so only a static side
      // can be clamped against
      boolean clampMin = !VSUtil.isDynamicValue(spinnerAssemblyInfo.getMinValue());
      boolean clampMax = !VSUtil.isDynamicValue(spinnerAssemblyInfo.getMaxValue());

      if(clampMin && spinnerAssemblyInfo.getSelectedObject() instanceof Number &&
         ((Number) spinnerAssemblyInfo.getSelectedObject()).doubleValue() < spinnerAssemblyInfo.getMin()){
         spinnerAssemblyInfo.setSelectedObject(spinnerAssemblyInfo.getMin());
      }

      if(clampMax && spinnerAssemblyInfo.getSelectedObject() instanceof Number &&
         ((Number) spinnerAssemblyInfo.getSelectedObject()).doubleValue() > spinnerAssemblyInfo.getMax()){
         spinnerAssemblyInfo.setSelectedObject(spinnerAssemblyInfo.getMax());
      }

      spinnerAssemblyInfo.setIncrementValue(numericRangePaneModel.getIncrement());

      spinnerAssemblyInfo.setPrimary(basicGeneralPaneModel.isPrimary());
      spinnerAssemblyInfo.setVisibleValue(basicGeneralPaneModel.getVisible());

      String table = resolveInputTableBinding(viewsheet.getViewsheet().getBaseWorksheet(),
         viewsheet.getViewsheet(), dataInputPaneModel.getTable(),
         dataInputPaneModel.getColumnValue());
      spinnerAssemblyInfo.setTableName(table == null ? "" : table);
      spinnerAssemblyInfo.setColumnValue(dataInputPaneModel.getColumnValue());
      spinnerAssemblyInfo.setRowValue(dataInputPaneModel.getRowValue());
      spinnerAssemblyInfo.setVariable(table != null && table.startsWith("$(") && table.endsWith(")"));
      spinnerAssemblyInfo.setWriteBackValue(dataInputPaneModel.isWriteBackDirectly());

      if(dataInputPaneModel.getDefaultValue() != null) {
         try {
            double dvalue = Double.valueOf(dataInputPaneModel.getDefaultValue());
            // a non-finite value is ignored like unparsable text; a finite one is clamped to
            // the static sides of the range just applied above, matching the selected-object
            // clamp
            if(Double.isFinite(dvalue)) {
               if(clampMin) {
                  dvalue = Math.max(dvalue, spinnerAssemblyInfo.getMin());
               }

               if(clampMax) {
                  dvalue = Math.min(dvalue, spinnerAssemblyInfo.getMax());
               }

               spinnerAssemblyInfo.setValue(dvalue);
            }
         }
         catch(Exception e) {
            //ignore it.
         }
      }

      LabelInfo labelInfo = spinnerAssemblyInfo.getLabelInfo();
      labelInfo.setLabelTextValue(inputLabelPaneModel.getLabelText());
      labelInfo.setLabelGapValue(inputLabelPaneModel.getLabelGap());
      labelInfo.setLabelPositionValue(inputLabelPaneModel.getLabelPosition());
      labelInfo.setLabelVisibleValue(inputLabelPaneModel.isShowLabel() + "");

      spinnerAssemblyInfo.setScriptEnabled(vsAssemblyScriptPaneModel.scriptEnabled());
      spinnerAssemblyInfo.setScript(vsAssemblyScriptPaneModel.expression());

      this.vsObjectPropertyService.editObjectProperty(
         viewsheet, spinnerAssemblyInfo, objectId, basicGeneralPaneModel.getName(), linkUri,
         principal, commandDispatcher);

      return null;
   }


   private void setListValues(ComboBoxVSAssemblyInfo assemblyInfo,
                              ComboboxPropertyDialogModel model,
                              RuntimeViewsheet viewsheet,
                              Principal principal)
      throws Exception
   {
      ComboboxGeneralPaneModel comboboxGeneralPaneModel = model.getComboboxGeneralPaneModel();
      ListValuesPaneModel listValuesPaneModel = comboboxGeneralPaneModel.getListValuesPaneModel();
      ComboBoxEditorModel comboBoxEditorModel = listValuesPaneModel.getComboBoxEditorModel();
      SelectionListDialogModel selectionListDialogModel =
         comboBoxEditorModel.getSelectionListDialogModel();
      SelectionListEditorModel selectionListEditorModel =
         selectionListDialogModel.getSelectionListEditorModel();
      VariableListDialogModel variableListDialogModel =
         comboBoxEditorModel.getVariableListDialogModel();

      assemblyInfo.setSortTypeValue(listValuesPaneModel.getSortType());
      assemblyInfo.setEmbeddedDataDownValue(listValuesPaneModel.isEmbeddedDataDown());

      ListData listData = new ListData();

      assemblyInfo.setDataType(comboBoxEditorModel.getDataType());
      assemblyInfo.setCalendar(comboBoxEditorModel.isCalendar());
      assemblyInfo.setServerTimeZone(comboBoxEditorModel.isServerTZ());
      String dataType = comboBoxEditorModel.getDataType();
      boolean isDate = Tool.equals(XSchema.DATE, dataType) ||
         Tool.equals(XSchema.TIME_INSTANT, dataType);
      String minDate = isDate ? comboBoxEditorModel.getMinDate() : null;
      String maxDate = isDate ? comboBoxEditorModel.getMaxDate() : null;
      assemblyInfo.setMinDateValue(minDate);
      assemblyInfo.setMaxDateValue(maxDate);
      assemblyInfo.setDefaultValue(comboBoxEditorModel.getDefaultValue());

      if(comboBoxEditorModel.isEmbedded()) {
         if(comboBoxEditorModel.isQuery()) {
            assemblyInfo.setSourceType(ListInputVSAssembly.MERGE_SOURCE);
         }
         else {
            assemblyInfo.setSourceType(ListInputVSAssembly.EMBEDDED_SOURCE);
         }
      }
      else if(comboBoxEditorModel.isQuery()) {
         assemblyInfo.setSourceType(ListInputVSAssembly.BOUND_SOURCE);
      }
      else {
         assemblyInfo.setSourceType(ListInputVSAssembly.NONE_SOURCE);
      }

      String dtype = variableListDialogModel.getDataType();
      List<Object> values = new ArrayList<>();

      for(String val : variableListDialogModel.getValues()) {
         values.add(val == null ? null : Tool.getData(dtype, val, true));
      }

      listData.setDataType(dtype);
      listData.setLabels(variableListDialogModel.getLabels());
      listData.setValues(values.toArray());
      assemblyInfo.setListData(listData);
      assemblyInfo.setForm(selectionListEditorModel.isForm());

      if(comboBoxEditorModel.isQuery()) {
         checkNewListTable(selectionListEditorModel.getTable(), assemblyInfo.getListBindingInfo(),
                           principal);
         ListBindingInfo listBindingInfo = new ListBindingInfo();
         listBindingInfo.setTableName(selectionListEditorModel.getTable());
         listBindingInfo = updateBindingInfo(listBindingInfo, selectionListEditorModel.getColumn(),
                                             selectionListEditorModel.getValue(), viewsheet, principal);
         assemblyInfo.setListBindingInfo(listBindingInfo);
      }
      else {
         assemblyInfo.setListBindingInfo(null);
      }
   }

   private int getWidth(String dataType, int width, String odataType) {
      if(width == getDefaultWidth(odataType)) {
         return getDefaultWidth(dataType);
      }

      return width;
   }

   private static int getDefaultWidth(String dataType) {
      int defaultWidth = AssetUtil.defw;

      if(XSchema.isDateType(dataType)) {
         defaultWidth = XSchema.TIME_INSTANT.equals(dataType) ?
            ComboBoxVSAssemblyInfo.TIME_INSTANT_DEFAULT_WIDTH :
            ComboBoxVSAssemblyInfo.TIME_DEFAULT_WIDTH;
      }

      return defaultWidth;
   }




   private boolean containsColumn(DataRef ref, DataRef[] refArray) {
      for(DataRef ref0 : refArray) {
         if(ref0 instanceof SortRef) {
            ref0 = ((SortRef) ref0).getDataRef();
         }

         if(Tool.equals(ref, ref0)) {
            return true;
         }
      }

      return false;
   }

   private void setListValues(CheckBoxVSAssemblyInfo assemblyInfo,
                              CheckboxPropertyDialogModel model,
                              RuntimeViewsheet viewsheet,
                              Principal principal)
      throws Exception
   {
      CheckboxGeneralPaneModel checkBoxGeneralPaneModel = model.getCheckboxGeneralPaneModel();
      ListValuesPaneModel listValuesPaneModel = checkBoxGeneralPaneModel.getListValuesPaneModel();
      ComboBoxEditorModel checkBoxEditorModel = listValuesPaneModel.getComboBoxEditorModel();
      SelectionListDialogModel selectionListDialogModel =
         checkBoxEditorModel.getSelectionListDialogModel();
      SelectionListEditorModel selectionListEditorModel =
         selectionListDialogModel.getSelectionListEditorModel();
      VariableListDialogModel variableListDialogModel =
         checkBoxEditorModel.getVariableListDialogModel();

      assemblyInfo.setSortTypeValue(listValuesPaneModel.getSortType());
      assemblyInfo.setEmbeddedDataDownValue(listValuesPaneModel.isEmbeddedDataDown());
      assemblyInfo.setSelectFirstItemValue(listValuesPaneModel.isSelectFirstItem());

      ListData listData = new ListData();
      assemblyInfo.setDataType(checkBoxEditorModel.getDataType());

      if(checkBoxEditorModel.isEmbedded()) {
         if(checkBoxEditorModel.isQuery()) {
            assemblyInfo.setSourceType(ListInputVSAssembly.MERGE_SOURCE);
         }
         else {
            assemblyInfo.setSourceType(ListInputVSAssembly.EMBEDDED_SOURCE);
         }
      }
      else if(checkBoxEditorModel.isQuery()) {
         assemblyInfo.setSourceType(ListInputVSAssembly.BOUND_SOURCE);
      }
      else {
         assemblyInfo.setSourceType(ListInputVSAssembly.NONE_SOURCE);
      }

      String dtype = variableListDialogModel.getDataType();
      List<Object> values = new ArrayList<>();

      for(String val : variableListDialogModel.getValues()) {
         values.add(val == null ? null : Tool.getData(dtype, val, true));
      }

      listData.setDataType(dtype);
      listData.setLabels(variableListDialogModel.getLabels());
      listData.setValues(values.toArray());
      assemblyInfo.setListData(listData);

      assemblyInfo.setForm(selectionListEditorModel.isForm());
      checkNewListTable(selectionListEditorModel.getTable(), assemblyInfo.getListBindingInfo(),
                        principal);
      ListBindingInfo listBindingInfo = new ListBindingInfo();
      listBindingInfo.setTableName(selectionListEditorModel.getTable());
      listBindingInfo = this.updateBindingInfo(listBindingInfo, selectionListEditorModel.getColumn(),
                                               selectionListEditorModel.getValue(), viewsheet, principal);
      assemblyInfo.setListBindingInfo(listBindingInfo);
   }

   public void onClick(String vsId, String name, String x, String y, String linkUri,
                       boolean isConfirm, List<UserMessage> usrmsg, Principal principal,
                       CommandDispatcher dispatcher) throws Exception
   {
      onClick(vsId, name, x, y, linkUri, isConfirm, usrmsg, principal, dispatcher, null);
   }

   /**
    * @param submitList the changed assembly list the values of a submit event were processed
    *                   into, or {@code null}.
    */
   private void onClick(String vsId, String name, String x, String y, String linkUri,
                        boolean isConfirm, List<UserMessage> usrmsg, Principal principal,
                        CommandDispatcher dispatcher, ChangedAssemblyList submitList)
      throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(vsId, principal);
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty()) {
         return;
      }

      WSExecution.setAssetQuerySandbox(box.get().getAssetQuerySandbox());

      try {
         process0(rvs, name, x, y, linkUri, isConfirm, usrmsg, principal, dispatcher,
                  submitList);
      }
      finally {
         WSExecution.setAssetQuerySandbox(null);
      }
   }

   private void process0(RuntimeViewsheet rvs, String name, String xstr, String ystr,
                         String linkUri, boolean isConfirm, List<UserMessage> usrmsg,
                         Principal principal, CommandDispatcher dispatcher,
                         ChangedAssemblyList submitList)
      throws Exception
   {
      Viewsheet vs = rvs.getViewsheet();
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(vs == null || box.isEmpty()) {
         return;
      }

      VSAssembly assembly = vs.getAssembly(name);

      if(assembly == null) {
         LOG.warn("Assembly is missing, failed to process on click event: {}", name);
         return;
      }

      if(!(assembly.getInfo() instanceof ClickableOutputVSAssemblyInfo ||
         assembly.getInfo() instanceof  ClickableInputVSAssemblyInfo))
      {
         return;
      }

      if(!assembly.getVSAssemblyInfo().isScriptEnabled()) {
         return;
      }

      ViewsheetSandbox box0 = getVSBoxFromRoot(name, box.get());

      if(box0 == null) {
         // If root sandbox does not have the box, then it may be in a nested sandbox
         box0 = getVSBox(name, box.get());
      }

      ViewsheetScope scope = box0.getScope();
      String script = null;

      if(assembly.getInfo() instanceof ClickableOutputVSAssemblyInfo) {
         script = ((ClickableOutputVSAssemblyInfo) assembly.getInfo()).getOnClick();
      }
      else {
         script = ((ClickableInputVSAssemblyInfo) assembly.getInfo()).getOnClick();
      }

      if(xstr != null && ystr != null) {
         scope.putMember("mouseX", xstr);
         scope.putMember("mouseY", ystr);
      }

      // after onClick event, the viewsheet will be refreshed, which reset
      // the runtime values. If the changes in onClick is applied to RValue,
      // they will be lost immediately.
      VSPropertyDescriptor.setUseDValue(true);

      try {
         scope.execute(script, assembly.getName());
      }
      finally {
         VSPropertyDescriptor.setUseDValue(false);
      }

      UserMessage msg = Tool.getUserMessage();

      if(usrmsg != null) {
         usrmsg.add(msg);
      }

      Set<AssemblyRef> set = new HashSet<>();
      //If property "refresh viewsheet after submit" of the submit button is checked,
      //we should update whole viewsheet after clicking the button.
      boolean refreshAll = assembly instanceof SubmitVSAssembly &&
         ((SubmitVSAssemblyInfo) assembly.getInfo()).isRefresh();
      // without the full refresh only the listed changes are sent, so keep the ones the
      // submitted values already caused, the submitted inputs included (Bug #78878)
      ChangedAssemblyList clist = !refreshAll && submitList != null ? submitList :
         this.coreLifecycleService.createList(true, dispatcher, rvs, linkUri);

      VSUtil.getReferencedAssets(script, set,
                                 name.contains(".") ? box0.getViewsheet() : vs, assembly);

      // the data assemblies the onClick script references. clist may already hold the
      // submitted inputs' changes, which were processed when they were applied
      List<AssemblyEntry> scriptDataList = new ArrayList<>();

      for(AssemblyRef ref : set) {
         switch(ref.getType()) {
         case AssemblyRef.OUTPUT_DATA:
            clist.getDataList().add(ref.getEntry());
            scriptDataList.add(ref.getEntry());
            break;
         case AssemblyRef.INPUT_DATA:
            clist.getDataList().add(ref.getEntry());
            scriptDataList.add(ref.getEntry());
            break;
         case AssemblyRef.VIEW:
            clist.getViewList().add(ref.getEntry());
            break;
         }
      }

      ArrayList<VSAssembly> inputAssemblies = new ArrayList<>();

      try {
         // fix bug1269914683174, need to refresh chart when the chart data changed
         // by onclick script
         for(AssemblyEntry obj : scriptDataList) {
            String name0 = obj.getAbsoluteName();
            VSAssembly assembly0 = (VSAssembly) vs.getAssembly(name0);

            if(assembly0 instanceof TableVSAssembly) {
               box.get().resetDataMap(name0);

               // @by yanie: fix #691, refresh FormTableLens after commit
               TableVSAssembly ta = (TableVSAssembly) assembly0;
               TableVSAssemblyInfo tinfo = (TableVSAssemblyInfo) ta.getInfo();

               if(tinfo.isForm()) {
                  FormTableLens flens = box.get().getFormTableLens(name0);

                  if(hasFormScript(script, name0) && flens.isChanged()) {
                     box.get().addScriptChangedForm(name0);
                  }

                  box.get().syncFormData(name0);
               }
            }
            else if(assembly0 instanceof CrosstabVSAssembly) {
               box.get().resetDataMap(name0);
            }
            else if(assembly0 instanceof ChartVSAssembly) {
               processChart(rvs, name0, linkUri, principal, dispatcher);
            }
            else if(assembly0 instanceof InputVSAssembly) {
               inputAssemblies.add(assembly0);
            }
         }

         for(VSAssembly inputAssembly : inputAssemblies) {
            box.get().processChange(inputAssembly.getAbsoluteName(),
                              VSAssembly.OUTPUT_DATA_CHANGED, clist);
         }

         if(refreshAll) {
            // resetRuntime=false: reset=true already re-executes every assembly against the
            // sandbox's current (in-memory) worksheet data, which is all "refresh viewsheet
            // after submit" needs. resetRuntime=true would additionally reload the base
            // worksheet from the asset repository (RuntimeViewsheet.resetRuntime() ->
            // Viewsheet.update()), discarding the embedded-table write that was just made
            // above for any submitted, non-submit-on-change input (e.g. a slider bound to an
            // embedded table cell) before it was ever persisted to storage.
            this.coreLifecycleService.refreshViewsheet(rvs, rvs.getID(), linkUri, dispatcher,
                                                       false, true, true, clist, false);
         }
         else {
            box.get().processChange(name, VSAssembly.INPUT_DATA_CHANGED, clist);
            coreLifecycleService.execute(rvs, name, linkUri, clist, dispatcher, true);
         }
      }
      finally {
         box.get().clearScriptChangedFormSet();
      }

      if(!isConfirm) {
         String cmsg = Tool.getConfirmMessage();
         Tool.clearConfirmMessage();

         if(cmsg != null) {
            try {
               scope.execute("confirmEvent.confirmed = false", ViewsheetScope.VIEWSHEET_SCRIPTABLE);
            }
            catch(Exception ignore) {
            }

            MessageCommand cmd = new MessageCommand();
            cmd.setMessage(cmsg);
            cmd.setType(MessageCommand.Type.CONFIRM);
            VSOnClickEvent event = new VSOnClickEvent();
            event.setConfirmEvent(true);
            cmd.addEvent("/events/onclick/" + name + "/" + xstr + "/" + ystr + "/" + true, event);
            dispatcher.sendCommand(cmd);
         }

         if(msg != null) {
            dispatcher.sendCommand(MessageCommand.fromUserMessage(msg));
         }
      }
   }

   private boolean hasFormScript(String script, String name) {
      if(!FormUtil.isFormEnabled()) {
         return false;
      }

      List<String> formFunc = new ArrayList<>();
      formFunc.add("setObject");
      formFunc.add("appendRow");
      formFunc.add("insertRow");
      formFunc.add("deleteRow");

      for(int i = 0; i < formFunc.size(); i++) {
         StringBuffer buffer = new StringBuffer();
         buffer.append(name);
         buffer.append(".");
         buffer.append(formFunc.get(i));

         if(script.indexOf(buffer.toString()) != -1) {
            return true;
         }
      }

      return false;
   }

   /**
    * Process chart when chart data changed.
    */
   private void processChart(RuntimeViewsheet rvs, String name, String linkUri,
                             Principal principal, CommandDispatcher dispatcher)
      throws Exception
   {
      Viewsheet vs = rvs.getViewsheet();
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(vs == null || box.isEmpty()) {
         return;
      }

      VSAssembly assembly = (VSAssembly) vs.getAssembly(name);
      box.get().clearGraph(name);
      coreLifecycleService.refreshVSAssembly(rvs, assembly, dispatcher);
   }

   /**
    * If viewsheet is embeded, get matching sandbox.
    */
   private ViewsheetSandbox getVSBox(String name, ViewsheetSandbox box0) {
      if(name.indexOf(".") == -1) {
         return box0;
      }

      int index = name.indexOf(".");
      String vsName = name.substring(0, index);
      box0 = box0.getSandbox(vsName);

      return getVSBox(name.substring(index + 1, name.length()), box0);
   }

   private ViewsheetSandbox getVSBoxFromRoot(String name, ViewsheetSandbox box) {
      try {
         int index = name.lastIndexOf(".");
         String vsName = index > -1 ? name.substring(0, index) : name;
         return box.getSandbox(vsName);
      }
      catch(Exception ignore) {
         return null;
      }
   }

   /**
    * Apply selection.
    *
    * @param assemblyName   the name of the selection assembly
    * @param selectedObject the selected object
    * @param principal      a principal identifying the current user.
    * @param dispatcher     the command dispatcher.
    *
    * @throws Exception if the selection could not be applied.
    */
   private int applySelection(String vsId, String assemblyName, Object selectedObject,
                              Principal principal, CommandDispatcher dispatcher)
      throws Exception
   {
      if(assemblyName == null) {
         return 0;
      }

      RuntimeViewsheet rvs =
         vsObjectService.getRuntimeViewsheet(vsId, principal);
      final Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty()) {
         return 0;
      }

      int hint;

      // Only adopt the dispatcher's socket session when it actually has one (a real STOMP
      // dispatcher from a native browser controller). A CapturingCommandDispatcher (used by the
      // programmatic input service) has no real session and would otherwise clobber the
      // already-correct connected-browser session id, silently disabling
      // the sheet broadcast service's refresh broadcast for every programmatic-driven input change.
      if(dispatcher.getSessionId() != null) {
         rvs.setSocketSessionId(dispatcher.getSessionId());
         rvs.setSocketUserName(dispatcher.getUserName());
      }

      box.get().lockWrite();

      try {
         hint = applySelection0(rvs, assemblyName, selectedObject, dispatcher);
      }
      finally {
         box.get().unlockWrite();
      }

      return hint;
   }

   /**
    * Converts a requested value into the value the input stores for it: a calendar combo box's
    * wall clock date becomes the date it names, every value is converted to the assembly's data
    * type (a date or time input drops what its type cannot hold), and a slider with snap on moves
    * it onto its increment grid. This is the conversion {@code applySelection0} applies before
    * {@code setSelectedObject}; callers that need to know what a write will be stored as (the
    * external-service {@code InputValueService}) use it too, so the two never drift apart. Only the first value
    * is converted: a check box converts each of its values separately.
    *
    * @param values the requested value(s), or null for none.
    *
    * @return the value to hand to {@code setSelectedObject}.
    */
   public static Object convertSelected(InputVSAssemblyInfo info, String type, Object[] values) {
      // don't write back into values[], it may alias the caller's array
      Object firstValue = values == null || values.length == 0 ? null : values[0];

      if(firstValue != null && info instanceof ComboBoxVSAssemblyInfo cinfo && cinfo.isCalendar()) {
         firstValue = convertWallClockDate(type, firstValue);
      }

      Object obj = firstValue == null ? null :
         ListInputVSAssemblyInfo.getInputData(type, firstValue);

      if(values !=null && values.length > 0 && obj == null && type.equals(CoreTool.BOOLEAN) && values[0].equals("")) {
         obj = "";
      }

      // the blank item of a combo box list is "", which has no typed value, keep it so that
      // validate selects the blank item instead of the first item (Bug #83268). A radio button
      // keeps its blank item as null, which already matches.
      if(obj == null && "".equals(firstValue) &&
         info instanceof ComboBoxVSAssemblyInfo cbi && !cbi.isCalendar())
      {
         obj = "";
      }

      return info instanceof SliderVSAssemblyInfo sinfo ? snapToIncrement(sinfo, obj) : obj;
   }

   private int applySelection0(RuntimeViewsheet rvs, String assemblyName, Object selectedObject,
                                CommandDispatcher dispatcher)
      throws Exception
   {
      Viewsheet vs = rvs.getViewsheet();

      if(vs == null) {
         return 0;
      }

      // binding may be caused by variable, should retry mv if necessary
      rvs.resetMVOptions();
      VSAssembly vsAssembly = vs.getAssembly(assemblyName);

      if(!(vsAssembly instanceof InputVSAssembly assembly)) {
         return 0;
      }

      Object[] values;

      if(selectedObject == null) {
         values = null;
      }
      else if(selectedObject.getClass().isArray()) {
         values = (Object[]) selectedObject;
      }
      else if(selectedObject instanceof java.util.List) {
         values = ((java.util.List) selectedObject).toArray();
      }
      else {
         values = new Object[] { selectedObject };
      }

      InputVSAssemblyInfo info = (InputVSAssemblyInfo) assembly.getVSAssemblyInfo();
      String type = assembly.getDataType();
      Object obj = convertSelected(info, type, values);

      int hint0;

      if(info instanceof SliderVSAssemblyInfo) {
         hint0 = info.setSelectedObject(obj);
         coreLifecycleService.refreshVSAssembly(rvs, info.getAbsoluteName(), dispatcher);
      }
      else if(info instanceof SpinnerVSAssemblyInfo) {
         hint0 = info.setSelectedObject(obj);
      }
      else if(info instanceof CheckBoxVSAssemblyInfo) {
         Object[] objs = values == null ? null : new Object[values.length];

         if(values != null) {
            for(int i = 0; i < values.length; i++) {
               objs[i] = ListInputVSAssemblyInfo.getInputData(type, values[i]);
            }
         }

         hint0 = info.setSelectedObjects(objs);
      }
      else if(info instanceof RadioButtonVSAssemblyInfo) {
         hint0 = info.setSelectedObject(obj);
      }
      else if(info instanceof ComboBoxVSAssemblyInfo) {
         hint0 = info.setSelectedObject(obj);
      }
      else if(info instanceof TextInputVSAssemblyInfo) {
         ColumnOption option = ((TextInputVSAssemblyInfo) info).getColumnOption();

         if(!option.validate(obj)) {
            coreLifecycleService.sendMessage(
               option.getErrorMessage(obj), MessageCommand.Type.ERROR, dispatcher);
            return 0;
         }

         hint0 = info.setSelectedObject(obj);
      }
      else {
         return 0;
      }

      final int hint = hint0;

      final Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty()) {
         return 0;
      }

      final boolean form = info instanceof TextInputVSAssemblyInfo ||
         info instanceof ListInputVSAssemblyInfo;

      // @by stephenwebster, fix bug1386097203077
      // instead of dispatching the event, only attach the event to the
      // VSScope, otherwise, both the call to execute and the call to dispatchEvent
      // will execute the onLoad script.
      if(form) {
         ScriptEvent event0 = new InputScriptEvent(assemblyName, assembly);
         box.get().attachScriptEvent(event0);
      }

      if(info.getWriteBackValue()) {
         ViewsheetSandbox baseBox = box.get().getSandboxForAssembly(assemblyName);
         String tableName = VSUtil.stripOuter(info.getTableName());

         baseBox.writeBackFormDataDirectly(viewsheetService.getAssetRepository(),
                                           tableName, info.getColumnValue(),
                                           info.getRow(),
                                           info instanceof ComboBoxVSAssemblyInfo cbi ?
                                              cbi.getSelectedDataObject() :
                                              info.getSelectedObject());
      }

      final AssetQuerySandbox wbox = box.get().getAssetQuerySandbox();
      Worksheet ws = assembly.getViewsheet().getBaseWorksheet();
      refreshVariable(assembly, wbox, ws, vs);

      // if assembly is a variable then check if any worksheet tables depend on it and
      // clear any metadata that selection lists/trees might be using
      resetTableMetadata(assembly, ws, box.get());

      return hint;
   }

   private void refreshVS(String vsId, Principal principal, CommandDispatcher dispatcher,
                         Map<String, VSAssemblyInfo> oldCrosstabInfo,
                         String[] assemblyNames, Object[] selectedObjects, int[] hints,
                         @LinkUri String linkUri) throws Exception
   {
      RuntimeViewsheet rvs =
         vsObjectService.getRuntimeViewsheet(vsId, principal);
      final Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty()) {
         return;
      }

      box.get().lockWrite();

      try {
         refreshVS0(rvs, principal, dispatcher, oldCrosstabInfo,
                    assemblyNames, selectedObjects, hints, linkUri);
      }
      finally {
         box.get().unlockWrite();
      }

   }

   private void refreshVS0(RuntimeViewsheet rvs, Principal principal, CommandDispatcher dispatcher,
                           Map<String, VSAssemblyInfo> oldCrosstabInfo,
                           String[] assemblyNames, Object[] selectedObjects, int[] hints,
                           @LinkUri String linkUri) throws Exception
   {
      ChangedAssemblyList clist = vsObjectService.createList(true, dispatcher, rvs, linkUri);
      final Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();
      Viewsheet vs = rvs.getViewsheet();
      InputVSAssembly[] assemblies = new InputVSAssembly[assemblyNames.length];
      Object[] objs = new Object[selectedObjects.length];

      if(vs == null || box.isEmpty()) {
         return;
      }

      for(int i = 0; i < assemblyNames.length; i ++) {
         String assemblyName = assemblyNames[i];
         VSAssembly vsAssembly = vs.getAssembly(assemblyName);

         if(!(vsAssembly instanceof InputVSAssembly)) {
            return;
         }

         assemblies[i] = (InputVSAssembly) vsAssembly;
      }

      final AssetQuerySandbox wbox = box.get().getAssetQuerySandbox();
      boolean wsOutputDataChanged = false;
      // true to refresh all input assemblies.
      boolean refreshInput = true;

      for(int i = 0; i < assemblies.length; i ++) {
         InputVSAssembly assembly = assemblies[i];

         Worksheet ws = assembly.getViewsheet().getBaseWorksheet();
         String tname = assembly.getTableName();

         if(assembly.isVariable() && tname != null && tname.contains("$(")) {
            tname = tname.substring(2, tname.length() - 1);
         }

         Assembly wsAssembly = ws == null ? null : ws.getAssembly(tname);
         InputVSAssemblyInfo info = (InputVSAssemblyInfo) assembly.getVSAssemblyInfo();
         // if not refreshing vs on input submit, refresh all input assemblies so
         // cascading parameters will work. (57856)
         refreshInput = refreshInput && !info.isRefresh();

         if(wbox != null && (wsAssembly instanceof VariableAssembly) &&
            hints[i] ==VSAssembly.OUTPUT_DATA_CHANGED)
         {
            wsOutputDataChanged = true;
         }
         else {
            // @by stephenwebster, For Bug #1726, remove the synchronize
            // on the VSAQueryLock.  getVGraphPair.init uses graphLock and
            // the VSAQueryLock is obtained after it to maintain correct
            // locking order.  Any calls to get data from a graph most likely
            // should be routed through the VGraphPair instead of getting it
            // direct.  I tested a similar asset related to bug1350539979627
            // and could not reproduce it.  This change is commented out below.

            //synchronized(box.getVSAQueryLock()) {
            // here may be cause fire command, AddVSObjectCommand for chart,
            // then GetChartAreaEvent will be fired in flex, VSEventUtil.execte
            // may cause ViewsheetSandbox.cancel, if current time, the chart
            // is in get data from GetChartAreaEvent, will cause no data returned
            // see bug1350539979627

            // @by larryl, should not be necessary to reset, optimization
            // Bug #24751, some dependency assemblies don't refresh after applying selection
            if(info.isSubmitOnChange() && info.isRefresh()) {
               box.get().reset(clist);
               vsObjectService.execute(
                  rvs, assemblyNames[i], linkUri, hints[i] | VSAssembly.VIEW_CHANGED, dispatcher);
            }
         }
      }

      if(wsOutputDataChanged) {
         wbox.setIgnoreFiltering(false);
         coreLifecycleService.refreshEmbeddedViewsheet(rvs, linkUri, dispatcher);
         box.get().resetRuntime();
         // @by stephenwebster, For Bug #6575
         // refreshViewsheet() already calls reset() making this call redundant
         // It also has a side-effect of making the viewsheet load twice.
         // I double checked bug1391802567612 and it seems like it
         // is working as expected
         // box.reset(clist);
         coreLifecycleService.refreshViewsheet(
            rvs, rvs.getID(), linkUri, dispatcher, false, true, true, clist);
      }

      for(int i = 0; i < assemblies.length; i ++) {
         InputVSAssembly assembly = assemblies[i];
         Object selectedObject = selectedObjects[i];
         Object[] values;

         if(selectedObject == null) {
            values = null;
         }
         else if(selectedObject.getClass().isArray()) {
            values = (Object[]) selectedObject;
         }
         else if(selectedObject instanceof java.util.List) {
            values = ((java.util.List) selectedObject).toArray();
         }
         else {
            values = new Object[] { selectedObject };
         }

         String type = assembly.getDataType();
         objs[i] = values == null || values.length == 0 ? null : Tool.getData(type, values[0]);
         InputVSAssemblyInfo info = (InputVSAssemblyInfo) assembly.getVSAssemblyInfo();

         // @davidd bug1364406849572, refactored processing of shared filters to
         // external and local.
         vsObjectService.processExtSharedFilters(assembly, hints[i], rvs, principal, dispatcher);
         box.get().processSharedFilters(assembly, clist, true);
      }

      // @by ankitmathur, Fix Bug #4211, Use the old VSCrosstabInfo's to sync
      // new TableDataPaths.
      // this should happen before table is refreshed
      for(Assembly cassembly : vs.getAssemblies()) {
         if(cassembly instanceof CrosstabVSAssembly) {
            try {
               box.get().updateAssembly(cassembly.getAbsoluteName());
               CrosstabVSAssembly cross = (CrosstabVSAssembly) cassembly;
               CrosstabVSAssemblyInfo ocinfo = (CrosstabVSAssemblyInfo) oldCrosstabInfo.get(
                  cassembly.getName());
               FormatInfo finfo = cross.getFormatInfo();
               CrosstabVSAssemblyInfo ncinfo = (CrosstabVSAssemblyInfo) cross.getVSAssemblyInfo();

               boolean allAggregateChanges = Arrays.stream(objs)
                  .filter(Objects::nonNull)
                  .map(Object::toString)
                  .allMatch(objValue -> isAggregateChange(ncinfo.getVSCrosstabInfo(), objValue));

               if(allAggregateChanges) {
                  continue;
               }

               TableHyperlinkAttr hyperlink = ncinfo.getHyperlinkAttr();
               TableHighlightAttr highlight = ncinfo.getHighlightAttr();

               if(finfo != null) {
                  synchronized(finfo.getFormatMap()) {
                     VSUtil.syncCrosstabPath(cross, ocinfo, false, finfo.getFormatMap(), true);
                  }
               }

               if(hyperlink != null) {
                  VSUtil.syncCrosstabPath(cross, ocinfo, false, hyperlink.getHyperlinkMap(), true);
               }

               if(highlight != null) {
                  VSUtil.syncCrosstabPath(cross, ocinfo, false, highlight.getHighlightMap(), true);
               }
            }
            catch(Exception ex) {
               LOG.warn("Failed to sync Crosstab paths", ex);
            }
         }
      }

      for(InputVSAssembly assembly : assemblies) {
         InputVSAssemblyInfo info = (InputVSAssemblyInfo) assembly.getVSAssemblyInfo();

         // fix bug1368262989004, fix this bug same as bug1366884826731, now
         // no matter process share filter whether success or not, we should
         // also execute, or some dependency assembly will not refresh.
         if(info.isSubmitOnChange()) {
            if(Arrays.asList(assemblyNames).contains(info.getAbsoluteName())) {
               box.get().processChange(assembly.getAbsoluteName(), VSAssembly.INPUT_DATA_CHANGED, clist);
            }

            List<VSAssembly> titled = new ArrayList<>();

            for(Assembly a : vs.getAssemblies()) {
               if(isAssemblyReferenced(assembly, a)) {
                  // Bug #71186, execute dynamic values
                  if(a instanceof OutputVSAssembly) {
                     box.get().updateAssembly(a.getAbsoluteName());

                     // a KPI card's pieces run with its view, which only a refresh runs
                     if(hasRichTitle(a) && !info.isRefresh()) {
                        updateRichTitle(box.get(), (VSAssembly) a);
                     }
                  }
                  // match a rich title's rules before the refresh copies the chart
                  else if(isRichTitleWithData(a)) {
                     updateRichTitle(box.get(), (VSAssembly) a);
                  }
                  // a refresh has run the view with its title, else nothing runs it
                  else if(hasRichTitle(a) && !info.isRefresh()) {
                     updateRichTitle(box.get(), (VSAssembly) a);

                     // its new title needs no data
                     if(isReferencedByTitleOnly(assembly, (VSAssembly) a)) {
                        titled.add((VSAssembly) a);
                        continue;
                     }
                  }

                  clist.getDataList().add(a.getAssemblyEntry());
               }
               // Update hyperlink variable tables for otherwise unrelated assemblies
               else if(a instanceof OutputVSAssembly && !clist.contains(a.getAssemblyEntry())) {
                  OutputVSAssemblyInfo assemblyInfo = (OutputVSAssemblyInfo) a.getInfo();

                  if(assemblyInfo.getHyperlink() != null &&
                     assemblyInfo.getHyperlink().isSendReportParameters())
                  {
                     clist.getDataList().add(a.getAssemblyEntry());
                  }
               }
               else if(a instanceof Viewsheet) {
                  addEmbeddedHyperlinkAssemblies((Viewsheet) a, clist);
               }
            }

            // sent by the execution when something else in it changed too
            titled.removeIf(a -> isSent(clist, a.getAssemblyEntry()));
            vsObjectService.execute(rvs, assembly.getName(), linkUri, clist, dispatcher, true);

            for(VSAssembly a : titled) {
               coreLifecycleService.refreshVSAssembly(rvs, a, dispatcher);
            }

            if(info.isRefresh()) {
               vsObjectService.layoutViewsheet(rvs, linkUri, dispatcher);
            }
         }
      }

      if(refreshInput) {
         for(Assembly assembly : vs.getAssemblies()) {
            if(assembly instanceof InputVSAssembly) {
               box.get().executeView(assembly.getAbsoluteName(), true);
               coreLifecycleService.refreshVSAssembly(rvs, (VSAssembly) assembly, dispatcher);
            }
         }
      }
   }

   // whether executing the list sends the assembly
   private static boolean isSent(ChangedAssemblyList clist, AssemblyEntry entry) {
      return !clist.getProcessedList().contains(entry) &&
         (clist.getDataList().contains(entry) || clist.getViewList().contains(entry));
   }

   private boolean isAssemblyReferenced(InputVSAssembly input, Assembly assembly) {
      if(input.getAbsoluteName().equals(assembly.getAbsoluteName())) {
         return false;
      }

      String inputName = input.getName();

      if(assembly instanceof VariableProvider) {
         if(isVariableProviderReferenced(inputName, (VariableProvider) assembly)) {
            return true;
         }
      }

      if(assembly instanceof VSAssembly) {
         if(isVSAssemblyReferenced("$(" + inputName + ")", (VSAssembly) assembly)) {
            return true;
         }

         // check for inputName.value in the script
         if(isVSAssemblyReferenced(inputName + ".value", (VSAssembly) assembly)) {
            return true;
         }
      }

      if(isRichTitleReferenced(input, assembly)) {
         return true;
      }

      if(assembly instanceof CalcTableVSAssembly calc) {
         TableLayout layout = calc.getTableLayout();
         return layout != null && isTableLayoutReferenced(inputName, layout);
      }

      return false;
   }

   // a rich title, or a chart's footer, which runs with it
   private static boolean hasRichTitle(Assembly assembly) {
      RichTitleAssemblyInfo host = RichTitleAssemblyInfo.of(assembly);
      return host != null && (host.getRichTitle() != null ||
         host instanceof ChartVSAssemblyInfo chart && chart.getFooter() != null);
   }

   // a rich title whose values run with the data of its assembly
   private static boolean isRichTitleWithData(Assembly assembly) {
      return hasRichTitle(assembly) &&
         RichTitleAssemblyInfo.of(assembly).isTitleEvaluatedWithData();
   }

   // nothing but the rich title of the assembly reads the input
   private boolean isReferencedByTitleOnly(InputVSAssembly input, VSAssembly assembly) {
      VSAssembly copy = (VSAssembly) assembly.clone();
      RichTitleAssemblyInfo info = RichTitleAssemblyInfo.of(copy);
      info.setRichTitle(null);

      // the plain title is not drawn while a rich title is set
      if(info instanceof TitledVSAssemblyInfo plain) {
         plain.setTitleValue(null);
      }

      return !isAssemblyReferenced(input, copy);
   }

   // a failing title script must not abort the submit, as in the chart's own refresh
   private static void updateRichTitle(ViewsheetSandbox box, VSAssembly assembly) {
      try {
         if(isRichTitleWithData(assembly)) {
            box.updateAssembly(assembly.getAbsoluteName());
         }
         else {
            // the data of a KPI card may read the input, and its pieces read the data
            if(assembly instanceof OutputVSAssembly) {
               box.resetDataMap(assembly.getAbsoluteName());
               box.executeOutput(assembly.getAssemblyEntry());
            }

            box.executeView(assembly.getAbsoluteName(), true);
         }
      }
      catch(ConfirmException ex) {
         // ignored, as in the chart's own refresh
      }
      catch(ChangeCancelledException ex) {
         LOG.debug("{} is not updated, cancelled by a newer request",
                   assembly.getAbsoluteName(), ex);
      }
      catch(ScriptException ex) {
         VSEventUtil.tolerateScriptError(ex);
      }
      catch(LockRestoreException ex) {
         // the caller's sandbox lock was lost, don't go on as if it were held
         throw ex;
      }
      catch(Exception ex) {
         LOG.warn("Failed to update a viewsheet assembly before its refresh", ex);
      }

      // the refresh sends the chart without executing its view; a failed read shows the runs
      try {
         box.updateRichTitlePresence(
            assembly, RichTitleAssemblyInfo.of(assembly).getRichTitle());
      }
      catch(ChangeCancelledException ex) {
         // a newer change or query loads the chart, go on with the submit
         LOG.debug("Series presence of {} skipped, cancelled by a newer request",
                   assembly.getAbsoluteName(), ex);
      }
   }

   // a threshold of the rich title's rules reads the input
   private static boolean isRichTitleReferenced(InputVSAssembly input, Assembly assembly) {
      if(!hasRichTitle(assembly)) {
         return false;
      }

      Set<AssemblyRef> refs = new HashSet<>();
      RichTitleAssemblyInfo.of(assembly).getRichTitleDependeds(refs);
      AssemblyEntry entry = input.getAssemblyEntry();
      return refs.stream().anyMatch(ref -> entry.equals(ref.getEntry()));
   }

   private boolean isVariableProviderReferenced(String varName, VariableProvider provider) {
      for(UserVariable var : provider.getAllVariables()) {
         if(Objects.equals(var.getName(), varName)) {
            return true;
         }
      }

      return false;
   }

   private boolean isVSAssemblyReferenced(String inputVar, VSAssembly assembly) {
      if(isAssemblyReferenced(inputVar, assembly.getDynamicValues())) {
         return true;
      }

      if(isAssemblyReferenced(inputVar, assembly.getViewDynamicValues(true))) {
         return true;
      }

      return isAssemblyReferenced(inputVar, assembly.getHyperlinkDynamicValues());
   }

   private boolean isAssemblyReferenced(String varName, List<DynamicValue> list) {
      return list != null && list.stream()
         .map(DynamicValue::getDValue)
         .anyMatch(v -> Objects.equals(varName, v) ||
            (VSUtil.isScriptValue(v) && v.contains(varName)));
   }

   private boolean isTableLayoutReferenced(String inputName, TableLayout layout) {
      for(Enumeration<?> e = layout.getAllVariables(); e.hasMoreElements(); ) {
         UserVariable var = (UserVariable) e.nextElement();

         if(Objects.equals(var.getName(), inputName)) {
            return true;
         }
      }

      return isCellReferenced(inputName, layout);
   }

   private boolean isCellReferenced(String inputName, TableLayout layout) {
      if(layout.isCalc()) {
         Pattern pattern1 = Pattern.compile("^\\s*" + inputName + "\\s*\\.\\s*value\\s*$");
         Pattern pattern2 = Pattern.compile("^\\s*" + inputName + "\\s*\\.\\s*value\\W");
         Pattern pattern3 = Pattern.compile("\\W" + inputName + "\\s*\\.\\s*value\\W");
         Pattern pattern4 = Pattern.compile("\\W" + inputName + "\\s*\\.\\s*value\\s*$");

         for(BaseLayout.Region region : layout.getRegions()) {
            for(int r = 0; r < region.getRowCount(); r++) {
               for(int c = 0; c < region.getColCount(); c++) {
                  TableCellBinding cell = (TableCellBinding) region.getCellBinding(r, c);

                  if(cell != null && cell.getType() == CellBinding.BIND_FORMULA) {
                     String formula = cell.getValue();

                     if(formula != null && (
                        pattern1.matcher(formula).find() ||
                        pattern2.matcher(formula).find() ||
                        pattern3.matcher(formula).find() ||
                        pattern4.matcher(formula).find()))
                     {
                        // could possibly return false positives, but the possibility should be
                        // minimized by the regular expressions used to match the input reference
                        return true;
                     }
                  }
               }
            }
         }
      }

      return false;
   }

   private void addEmbeddedHyperlinkAssemblies(Viewsheet vs, ChangedAssemblyList clist) {
      for(Assembly a : vs.getAssemblies()) {
         if(a instanceof OutputVSAssembly && !clist.contains(a.getAssemblyEntry())) {
            OutputVSAssemblyInfo assemblyInfo = (OutputVSAssemblyInfo) a.getInfo();

            if(assemblyInfo.getHyperlink() != null &&
               assemblyInfo.getHyperlink().isSendReportParameters())
            {
               clist.getDataList().add(a.getAssemblyEntry());
            }
         }
         else if(a instanceof Viewsheet) {
            addEmbeddedHyperlinkAssemblies((Viewsheet) a, clist);
         }
      }
   }

   private Map<String, VSAssemblyInfo> getOldCrosstabInfo(String vsId, Principal principal) throws Exception {
      // @by ankitmathur, Fix Bug #4211, Need to maintain the old instances of
      // all VSCrosstabInfo's which can be used to sync the new/updated
      // TableDataPaths after the assembly is updated.
      RuntimeViewsheet rvs =
         vsObjectService.getRuntimeViewsheet(vsId, principal);
      Viewsheet vs = rvs.getViewsheet();
      Map<String, VSAssemblyInfo> oldCrosstabInfo = new HashMap<>();

      if(vs == null) {
         return oldCrosstabInfo;
      }

      Assembly[] assemblyList = vs.getAssemblies();

      for(Assembly casembly : assemblyList) {
         if(casembly instanceof CrosstabVSAssembly) {
            oldCrosstabInfo.put(
               casembly.getName(), ((CrosstabVSAssembly) casembly).getVSAssemblyInfo().clone());
         }
      }

      return oldCrosstabInfo;
   }

   /**
    * Get the rows of a column.
    * @param rvs        Runtime Viewsheet
    * @param table      the table
    * @param column     the column
    * @param principal  the principal user
    * @return the rows
    */
   public String[] getColumnRows(RuntimeViewsheet rvs, String table,
                                 String column, Principal principal)
   {
      Viewsheet vs = rvs.getViewsheet();
      String[] rows = new String[0];

      if(vs == null || column == null) {
         return rows;
      }

      Worksheet ws = vs.getBaseWorksheet();

      if(ws != null && VSEventUtil.checkBaseWSPermission(
         vs, principal, viewsheetService.getAssetRepository(), ResourceAction.READ))
      {
         TableAssembly tableAssembly = (TableAssembly) ws.getAssembly(table);

         if(tableAssembly instanceof SnapshotEmbeddedTableAssembly) {
            XSwappableTable stable = ((SnapshotEmbeddedTableAssembly)tableAssembly).getTable();
            ColumnRef colRef = new ColumnRef(new AttributeRef(null, column));
            int col = AssetUtil.findColumn(stable, colRef);

            if(col != -1) {
               rows = new String[stable.getRowCount()];

               for(int i = stable.getHeaderRowCount(); i < stable.getRowCount(); i++) {
                  rows[i] = Tool.toString(stable.getObject(i, col));
               }
            }
         }
         else if(tableAssembly instanceof EmbeddedTableAssembly) {
            XEmbeddedTable data =
               VSEventUtil.getVSEmbeddedData((EmbeddedTableAssembly) tableAssembly);
            ColumnRef colRef = new ColumnRef(new AttributeRef(null, column));
            int col = AssetUtil.findColumn(data, colRef);

            if(col != -1) {
               rows = new String[data.getRowCount()];

               for(int i = data.getHeaderRowCount(); i < data.getRowCount(); i++) {
                  rows[i] = Tool.toString(data.getObject(i, col));
               }
            }
         }
      }

      return rows;
   }

   /**
    * Get tables available in viewsheet as tree. Mimic of GetTablesEvent for data input
    * @param rvs        the runtime viewsheet
    * @param principal  the principal user
    * @return the tree model for the tables
    */
   public TreeNodeModel getInputTablesTree(RuntimeViewsheet rvs, boolean onlyVars,
                                           Principal principal)
   {
      List[] lists = getInputTables(rvs, true, onlyVars, principal);
      List<TreeNodeModel> tableChildren = new ArrayList<>();
      List<TreeNodeModel> variableChildren = new ArrayList<>();

      if(lists != null) {
         for(Assembly table : (List<Assembly>) lists[0]) {
            String name = table.getName();
            String normalizedName = name;
            String description = ((TableAssembly) table).getDescription() != null ?
               ((TableAssembly) table).getDescription() : "";

            if(name.endsWith("_VSO")) {
               normalizedName = name.substring(0, name.length() - 4);
            }

            normalizedName = VSUtil.stripOuter(name);

            tableChildren.add(TreeNodeModel.builder()
                                 .label(Tool.localize(normalizedName))
                                 .data(name)
                                 .leaf(true)
                                 .tooltip(description)
                                 .type("table")
                                 .build());
         }

         for(VariableEntry ve : (List<VariableEntry>) lists[1]) {
            variableChildren.add(TreeNodeModel.builder()
               .label(Tool.localize(ve.label != null && ve.label.length() != 0 ? ve.label :
                ve.value))
               .data("$(" + ve.value + ")")
               .leaf(true)
               .type("variable")
               .build());
         }
      }

      List<TreeNodeModel> treeChildren = new ArrayList<>();

      treeChildren.add(TreeNodeModel.builder()
                          .label(Catalog.getCatalog().getString("None"))
                          .data("")
                          .leaf(true)
                          .type("none")
                          .build());

      if(!onlyVars) {
         treeChildren.add(TreeNodeModel.builder()
                             .label(Catalog.getCatalog().getString("Tables"))
                             .data("Tables")
                             .leaf(false)
                             .type("folder")
                             .children(tableChildren)
                             .build());
      }

      treeChildren.add(TreeNodeModel.builder()
                          .label(Catalog.getCatalog().getString("Variables"))
                          .data("Variables")
                          .leaf(false)
                          .type("folder")
                          .children(variableChildren)
                          .build());

      return TreeNodeModel.builder().children(treeChildren).build();
   }

   /**
    * Get tables available in viewsheet arrays. Mimic of GetTablesEvent for selection list
    * @param rvs        the runtime viewsheet
    * @param principal  the principal user
    * @return the tree model for the tables
    */
   public List<String[]> getInputTablesArray(RuntimeViewsheet rvs, Principal principal) {
      List[] lists = getInputTables(rvs, false, false, principal);
      List<String> tables = new ArrayList<>();
      List<String> descriptions = new ArrayList<>();
      List<String> localizedTables = new ArrayList<>();
      List<String[]> result = new ArrayList<>();
      Viewsheet vs = rvs.getViewsheet();
      AssetEntry baseEntry = vs.getBaseEntry();

      if(lists != null) {
         for(Assembly table : (List<Assembly>) lists[0]) {
            String name = table.getName();
            String normalizedName = name;
            String description = baseEntry.isLogicModel() || baseEntry.isQuery() ?
               baseEntry.getProperty("Tooltip") : ((TableAssembly) table).getDescription();

            tables.add(name);
            descriptions.add(description);
            localizedTables.add(Tool.localize(normalizedName));
         }
      }

      result.add(tables.toArray(new String[0]));
      result.add(localizedTables.toArray(new String[0]));
      result.add(descriptions.toArray(new String[0]));
      return result;
   }

   /**
    * Get tables available in viewsheet. Mimic of GetTablesEvent
    * @param rvs        the runtime viewsheet
    * @param embedded   only get embedded tables
    * @param onlyVars   only get variables
    * @param principal  the principal user
    * @return the tables and variable tables lists
    */
   public List[] getInputTables(RuntimeViewsheet rvs, boolean embedded,
                                boolean onlyVars, Principal principal)
   {
      Viewsheet vs = rvs.getViewsheet();

      if(vs == null) {
         return null;
      }

      Worksheet ws = vs.getBaseWorksheet();
      List<Assembly> tableList =  new ArrayList<>();
      List<VariableEntry> variableList =  new ArrayList<>();
      List[] result = {tableList, variableList};

      if(ws != null && VSEventUtil.checkBaseWSPermission(vs, principal,
                                           viewsheetService.getAssetRepository(), ResourceAction.READ))
      {
         Assembly[] assemblies = ws.getAssemblies();

         for(Assembly assembly : assemblies) {
            if(!assembly.isVisible()) {
               continue;
            }

            if(embedded) {
               if(!onlyVars && assembly instanceof TableAssembly tableAssembly) {
                  TableAssembly embeddedAssembly = getBaseEmbedded(tableAssembly);

                  if(embeddedAssembly != null && tableAssembly.isVisibleTable()) {
                     tableList.add(embeddedAssembly);

                  }
               }

               if(assembly instanceof VariableAssembly va) {
                  VariableEntry ve = new VariableEntry(va.getVariable().getAlias(),
                                                       va.getVariable().getName());

                  if(!variableList.contains(ve)) {
                     variableList.add(ve);
                  }
               }
            }
            else if(assembly instanceof TableAssembly) {
               if(((TableAssembly) assembly).isVisibleTable()) {
                  tableList.add(assembly);
               }
            }
         }

         if(embedded) {
            UserVariable[] uvars = ws.getAllVariables();

            for(UserVariable uvar : uvars) {
               if(uvar != null) {
                  VariableEntry ve = new VariableEntry(uvar.getAlias(), uvar.getName());

                  if(!variableList.contains(ve)) {
                     variableList.add(ve);
                  }
               }
            }
         }

         tableList.sort(new VSEventUtil.WSAssemblyComparator(ws));
      }

      if(embedded) {
         Collections.sort(variableList);
      }

      return result;
   }

   /**
    * Check if the table is embedded.
    * @param table the table to check
    * @return the embedded table assembly
    */
   private TableAssembly getBaseEmbedded(TableAssembly table) {
      if(table == null) {
         return null;
      }

      if(VSEventUtil.isEmbeddedDataSource(table) &&
         !(table instanceof SnapshotEmbeddedTableAssembly))
      {
         return table;
      }

      TableAssembly embedded = null;
      String tname = table.getName();

      if(table instanceof EmbeddedTableAssembly) {
         embedded = table;
      }
      else if(table instanceof MirrorTableAssembly mtable) {
         String bname = mtable.getAssemblyName();

         if((bname.equals(tname + "_VSO") || bname.equals(tname + "_O")) &&
            mtable.getTableAssembly() instanceof EmbeddedTableAssembly)
         {
            embedded = mtable.getTableAssembly();
         }
      }

      if(embedded != null && !"true".equals(embedded.getProperty("auto.generate")) &&
         !(embedded instanceof SnapshotEmbeddedTableAssembly))
      {
         return embedded;
      }

      return null;
   }

   public ListBindingInfo updateBindingInfo(ListBindingInfo info, String column, String value,
                                            RuntimeViewsheet rvs, Principal principal)
      throws Exception
   {
      String table = info.getTableName();

      if(table != null && !table.isEmpty() && column != null &&
         !column.isEmpty() && value != null && !value.isEmpty())
      {
         ColumnSelection selection = vsColumnHandler.getTableColumns(rvs, table, principal);
         boolean colFound = false;
         boolean valFound = false;

         for(int i = 0; i < selection.getAttributeCount(); i++) {
            DataRef ref = selection.getAttribute(i);

            if(!colFound && column.equals(ref.getName())) {
               info.setLabelColumn(ref);
               colFound = true;
            }

            if(!valFound && value.equals(ref.getName())) {
               info.setValueColumn(ref);
               valFound = true;
            }

            if(colFound && valFound) {
               break;
            }
         }
      }

      return info;
   }

   public static final class VariableEntry implements Comparable{
      public VariableEntry(String label, String value) {
         this.label = label;
         this.value = value;
      }

      @Override
      public int compareTo(Object o) {
         VariableEntry that = (VariableEntry) o;

         if(this.label == null) {
            if(that.label == null) {
               return 0;
            }

            return -1;
         }
         else if(that.label == null) {
            return 1;
         }

         return this.label.compareTo(that.label);
      }

      @Override
      public boolean equals(Object o) {
         if(this == o) {
            return true;
         }

         if(o == null || getClass() != o.getClass()) {
            return false;
         }

         VariableEntry that = (VariableEntry) o;

         return this.value.equals(that.value);
      }

      @Override
      public int hashCode() {
         int result = label.hashCode();
         result = 31 * result + value.hashCode();
         return result;
      }

      private String label;
      private String value;
   }

   /**
    * Update the model with the data table related info
    * @param info      the assembly info
    * @param paneModel the model to update
    */
   public void getTableName(InputVSAssemblyInfo info, DataInputPaneModel paneModel) {
      String table = info.getTableName();

      if(table == null) {
         paneModel.setTableLabel(null);
         paneModel.setTable(null);
         paneModel.setVariable(info.isVariable());
         return;
      }

      if(table.startsWith("$(") && table.endsWith(")")) {
         table = table.substring(2, table.length() - 1);
      }

      Worksheet ws = info.getViewsheet().getBaseWorksheet();
      Assembly wsAssembly = ws == null ? null : ws.getAssembly(table);

      if(ws != null && wsAssembly == null && table.endsWith("_O")) {
         table = VSUtil.stripOuter(table);
         wsAssembly = ws.getAssembly(table);
      }

      String tableLabel = table; // for handle alias

      if(info.isVariable()) {
         VariableAssembly variableAssembly = (VariableAssembly) wsAssembly;

         //variable might not be in the baseworksheet
         if(variableAssembly != null) {
            String alias = variableAssembly.getVariable().getAlias();
            tableLabel = (alias == null || alias.isEmpty()) ?
               variableAssembly.getVariable().getName() : alias;
         }
      }
      else {
         tableLabel = VSUtil.stripOuter(tableLabel);
         tableLabel = Tool.localize(tableLabel);
      }

      paneModel.setTableLabel(tableLabel);
      paneModel.setTable(table);
      paneModel.setVariable(info.isVariable());
   }

   /**
    * Verify whether the input value is a part of the runtime Aggregates for the
    * Crosstab. If so, no need to sync the old TableDataPath.
    *
    * @param ncinfo VSCrosstabInfo which is generated after the assembly has
    *               been updated.
    * @param changedValue The new input value.
    *
    * @return <tt>true</tt> if the new input value is a runtime aggregate.
    */
   private boolean isAggregateChange(VSCrosstabInfo ncinfo, String changedValue) {
      if(ncinfo == null || ncinfo.getRuntimeAggregates() == null)
      {
         return false;
      }

      DataRef[] nAggRefs = ncinfo.getRuntimeAggregates();

      try {
         for(DataRef nagg : nAggRefs) {
            if(nagg.getName().contains(changedValue)) {
               return true;
            }
         }
      }
      catch(Exception ex) {
         //ignore the exception
      }

      return false;
   }

   /**
    * Resolves a Data Input pane's {@code table} value against the worksheet before it is
    * stored, instead of letting an unresolvable value be written silently (bug #76478):
    * {@code refreshVariable()} keys off this exact string later, at apply time, and no-ops
    * without any error if it doesn't match a real assembly or variable.
    *
    * <p>Accepts the correct {@code "$(varName)"} reference form as-is, provided the variable
    * actually exists; accepts any real worksheet table/assembly name as-is (a genuine
    * table+column binding); and normalizes two unambiguous natural mistakes into the
    * {@code "$(varName)"} form the runtime requires: a bare variable name with no
    * {@code $(...)} wrapping, and the Composer's own "Variables" tree folder label (not a
    * selectable leaf -- see {@link #getInputTablesTree}) combined with a {@code columnValue}
    * that names a real variable. Anything else is rejected loud, by field name, rather than
    * silently persisted as a broken binding.
    */
   private static String resolveInputTableBinding(Worksheet ws, Viewsheet vs, String table,
                                                   String columnValue)
   {
      if(table == null || table.isEmpty() || ws == null) {
         return table;
      }

      if(table.startsWith("$(") && table.endsWith(")")) {
         String vname = table.substring(2, table.length() - 1);

         if(!isKnownVariableName(ws, vs, vname)) {
            throw new MessageException("Unknown variable '" + vname + "' referenced by " +
               "table binding '" + table + "'. Use add_variable to create it first.");
         }

         return table;
      }

      if(isKnownVariableName(ws, vs, table)) {
         return "$(" + table + ")";
      }

      if(ws.getAssembly(table) != null) {
         return table;
      }

      if("Variables".equals(table) && columnValue != null && !columnValue.isEmpty() &&
         isKnownVariableName(ws, vs, columnValue))
      {
         return "$(" + columnValue + ")";
      }

      throw new MessageException("Unknown table binding '" + table + "' for this input. " +
         "It does not match a worksheet table or a worksheet variable; use " +
         "\"$(variableName)\" to bind to a variable.");
   }

   /**
    * Whether {@code table}/{@code columnValue}, once run through {@link
    * #resolveInputTableBinding}'s normalization above, resolve to a {@code "$(varName)"}
    * worksheet-variable reference.
    *
    * <p>Exposed (bug #76530) so {@code AssemblyPropertyService} can refuse an explicit
    * {@code dataInputPaneModel.variable} write that this class's own setters would otherwise
    * silently fail to honor: {@code setTextInputPropertyDialogModel}/
    * {@code setComboboxPropertyDialogModel}/{@code setSliderPropertyDialogModel}/
    * {@code setSpinnerPropertyDialogModel} never read {@code dataInputPaneModel.isVariable()} at
    * all -- the persisted flag is always this method's own answer, derived from {@code table}.
    */
   public static boolean resolvesToVariableBinding(Worksheet ws, Viewsheet vs, String table,
                                                    String columnValue)
   {
      String resolved = resolveInputTableBinding(ws, vs, table, columnValue);
      return resolved != null && resolved.startsWith("$(") && resolved.endsWith(")");
   }

   private static boolean isKnownVariableName(Worksheet ws, Viewsheet vs, String name) {
      if(ws == null || name == null) {
         return false;
      }

      Assembly assembly = ws.getAssembly(name);

      if(assembly instanceof VariableAssembly) {
         return true;
      }

      // A concrete worksheet assembly of this name (e.g. a real table) always outranks an
      // incidental UserVariable of the same name pulled in from some *other* assembly's own
      // condition/SQL params by Worksheet.getAllVariables() -- that fallback list is not
      // restricted to VariableAssembly-backed names.
      if(assembly != null) {
         return false;
      }

      ArrayList<UserVariable> variableList = new ArrayList<>();
      Viewsheet.mergeVariables(variableList, ws.getAllVariables());

      if(vs != null) {
         Viewsheet.mergeVariables(variableList, vs.getAllVariables());
      }

      for(UserVariable var : variableList) {
         if(var != null && name.equals(var.getName())) {
            return true;
         }
      }

      return false;
   }

   private void refreshVariable(VSAssembly assembly, AssetQuerySandbox wbox, Worksheet ws,
                                Viewsheet vs) throws Exception
   {
      if(!(assembly instanceof InputVSAssembly iassembly) || wbox == null || ws == null) {
         return;
      }

      Object cdata;
      Object mdata = null;

      if(iassembly instanceof SingleInputVSAssembly) {
         cdata = ((SingleInputVSAssembly) iassembly).getSelectedDataObject();
      }
      else if(iassembly instanceof CompositeInputVSAssembly) {
         Object[] objs =
            ((CompositeInputVSAssembly) iassembly).getSelectedObjects();
         cdata = objs == null || objs.length == 0 ? null : objs[0];
         mdata = objs == null || objs.length <= 1 ? null : objs;
      }
      else {
         throw new RuntimeException("Unsupported assembly found: " +
                                       assembly);
      }

      // an empty table name is unbound too (the property dialog stores "" for no binding),
      // so its value must go under the input's own name like ViewsheetSandbox does
      String tname = iassembly.getBindingTargetName();
      VariableTable vt = wbox.getVariableTable();

      if(tname != null) {
         Assembly ass = ws.getAssembly(tname);

         if(ass instanceof VariableAssembly) {
            vt.put(tname, mdata == null ? cdata : mdata);
            applyComboBoxDateFormat(iassembly, vt, tname);
            wbox.refreshVariableTable(vt);
         }
         else {
            ArrayList<UserVariable> variableList = new ArrayList<>();

            Viewsheet.mergeVariables(variableList, ws.getAllVariables());
            Viewsheet.mergeVariables(variableList, vs.getAllVariables());

            for(UserVariable var : variableList) {
               if(var != null && tname.equals(var.getName())) {
                  vt.put(tname, mdata == null ? cdata : mdata);
                  applyComboBoxDateFormat(iassembly, vt, tname);
                  break;
               }
            }

            wbox.refreshVariableTable(vt);
         }
      }
      else {
         vt.put(iassembly.getName(), mdata == null ? cdata : mdata);
         applyComboBoxDateFormat(iassembly, vt, iassembly.getName());
         wbox.refreshVariableTable(vt);
      }
   }

   private void applyComboBoxDateFormat(InputVSAssembly iassembly, VariableTable vt, String varName) {
      if(iassembly instanceof ComboBoxVSAssembly comboBox) {
         ComboBoxVSAssemblyInfo comboBoxInfo = (ComboBoxVSAssemblyInfo) comboBox.getVSAssemblyInfo();

         if(comboBoxInfo.isQueryDateFormat() && (XSchema.DATE.equals(comboBoxInfo.getDataType()) ||
            XSchema.TIME_INSTANT.equals(comboBoxInfo.getDataType()))) {
            vt.putFormat(varName, comboBoxInfo.getDateFormatPattern());
         }
         else {
            vt.removeFormat(varName);
         }
      }
   }

   /**
    * Reset table metadata for any worksheet tables that are dependent on
    * the variable of the input assembly
    */
   private void resetTableMetadata(InputVSAssembly inputAssembly, Worksheet ws,
                                   ViewsheetSandbox box)
   {
      if(!inputAssembly.isVariable()) {
         return;
      }

      String varName = inputAssembly.getTableName();

      if(varName != null && varName.contains("$(")) {
         varName = varName.substring(2, varName.length() - 1);
      }

      for(Assembly wsAssembly : ws.getAssemblies()) {
         if(!(wsAssembly instanceof TableAssembly tableAssembly)) {
            continue;
         }

         // loop through the table's variables
         for(UserVariable var : tableAssembly.getAllVariables()) {

            // if it matches to the variable name of the input assembly then reset metadata
            if(Tool.equals(var.getName(), varName)) {
               box.resetTableMetaData(tableAssembly.getName());
            }
         }
      }
   }


   /**
    * A cube table is resolved from its data source without a permission check, so a list
    * binding to a newly bound one is checked before it is set (Bug #77427).
    */
   private void checkNewListTable(String table, ListBindingInfo obinding, Principal principal) {
      queryManagerService.checkNewCubeTableReadPermission(
         table, obinding == null ? null : obinding.getTableName(), principal);
   }

   private final DataRefModelFactoryService dataRefModelFactoryService;
   private VSAssemblyInfoHandler vsAssemblyInfoHandler;
   private final VSObjectPropertyService vsObjectPropertyService;
   private final VSDialogService dialogService;
   private final VSTrapService trapService;
   private final VSObjectService vsObjectService;
   private final CoreLifecycleService coreLifecycleService;
   private final ViewsheetService viewsheetService;
   private final VSColumnHandler vsColumnHandler;
   private final QueryManagerService queryManagerService;
   private static final Pattern WALL_CLOCK_DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
   private static final Logger LOG = LoggerFactory.getLogger(VSInputService.class);
}
