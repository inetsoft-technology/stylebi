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

package inetsoft.web.composer.vs.objects.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.cluster.*;
import inetsoft.report.*;
import inetsoft.report.composition.*;
import inetsoft.report.composition.execution.SandboxDisposedException;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.internal.binding.ExpertNamedGroupInfo;
import inetsoft.report.internal.graph.ChangeChartProcessor;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.Catalog;
import inetsoft.util.DefaultComparator;
import inetsoft.util.MessageException;
import inetsoft.util.Tool;
import inetsoft.web.binding.command.SetVSBindingModelCommand;
import inetsoft.web.binding.handler.VSChartHandler;
import inetsoft.web.binding.model.BindingModel;
import inetsoft.web.binding.model.NamedGroupInfoModel;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import inetsoft.web.binding.service.VSBindingService;
import inetsoft.web.composer.vs.objects.event.GroupFieldsEvent;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.util.*;
import java.util.stream.Collectors;

@Service
@ClusterProxy
public class ComposerGroupColumnsService {

   public ComposerGroupColumnsService(ViewsheetService viewsheetService,
                                      VSBindingService bfactory,
                                      VSObjectPropertyService vsObjectPropertyService,
                                      DataRefModelFactoryService refModelService)
   {
      this.viewsheetService = viewsheetService;
      this.refModelService = refModelService;
      this.vsObjectPropertyService = vsObjectPropertyService;
      this.bfactory = bfactory;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   @ClusterWriteMethod
   public Void group(@ClusterProxyKey String runtimeId, GroupFieldsEvent event, String linkUri,
                     Principal principal, CommandDispatcher dispatcher) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      Viewsheet vs = rvs.getViewsheet();
      VSAssembly assembly = (VSAssembly) Tool.clone(vs.getAssembly(event.getName()));
      VSAssemblyInfo info = assembly.getVSAssemblyInfo();
      Object cinfo = null;
      String groupName = event.getPrevGroupName();
      String group = event.getGroupName();
      String[] value = event.getLabels();
      List<VSDimensionRef> refs = new ArrayList<>();

      if(assembly instanceof ChartVSAssembly) {
         cinfo = ((ChartVSAssemblyInfo) info).getVSChartInfo();
         VSChartInfo chartInfo = (VSChartInfo) cinfo;
         vs.clearSharedFrames();
         VSChartHandler.clearColorFrame(chartInfo, false, null);

         if(event.isLegend()) {
            refs = Arrays.stream(chartInfo.getAestheticRefs(false))
               .filter(ref -> ((VSDataRef) ref.getDataRef()).getFullName()
                  .equals(event.getColumnName()))
               .filter(ref -> ref.getDataRef() instanceof VSDimensionRef)
               .map(ref -> (VSDimensionRef) ref.getDataRef())
               .collect(Collectors.toList());
         }
         else {
            ChartRef chartRef = null;

            if(chartInfo instanceof RelationChartInfo && event.isAxis()) {
               ChartRef[] fields = (ChartRef[]) ArrayUtils.addAll(chartInfo.getXFields(),
                                                                  chartInfo.getYFields());

               if(fields != null) {
                  Optional<ChartRef> find = Arrays.stream(fields).
                     filter(field -> field != null && Tool.equals(event.getColumnName(),
                                                                  field.getFullName()))
                     .findFirst();

                  if(find.isPresent()) {
                     chartRef = find.get();
                  }
               }
            }

            if(chartRef == null) {
               chartRef = chartInfo.getFieldByName(event.getColumnName(), false);
            }

            chartRef = findDynamicChartRef(event.getColumnName(), chartInfo, chartRef);

            if(chartRef instanceof VSChartDimensionRef) {
               refs.add((VSChartDimensionRef) chartRef);
            }
         }
      }
      else if(assembly instanceof CrosstabVSAssembly) {
         VSDimensionRef ref = (VSDimensionRef) getCellDataRef(rvs, (CrosstabVSAssembly) assembly,
                                                              event.getRow(), event.getCol());
         TableDataPath tpath = getTablePath(rvs, (CrosstabVSAssembly) assembly,
                                            event.getRow(), event.getCol());
         cinfo = ((CrosstabVSAssemblyInfo) info).getVSCrosstabInfo();
         VSCrosstabInfo cross = (VSCrosstabInfo) cinfo;

         if(ref == null && tpath != null && tpath.getType() == TableDataPath.GROUP_HEADER) {
            String path = tpath.getPath()[tpath.getPath().length - 1];
            DataRef[] rows = cross.getRowHeaders();

            for(int i = 0; i < rows.length; i++) {
               VSDimensionRef row = (VSDimensionRef)rows[i];

               if(Tool.equals(row.getFullName(), path)) {
                  ref = row;
               }
            }
         }

         if(ref != null) {
            refs.add(ref);
         }

         Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

         if(box.isPresent()) {
            TableLens lens = (TableLens) box.get().getData(assembly.getAbsoluteName());
            value = getCrosstabValues(value, lens);
         }
      }

      List<VSDimensionRef> oldRefs = (List<VSDimensionRef>) Tool.clone(refs);

      if(refs.stream().anyMatch(dim -> dim.getNamedGroupInfo() instanceof DCNamedGroupInfo)) {
         return null;
      }

      // A chart write promotes a value group to an Expert group of per-member conditions;
      // turn that shape back into the literal group it is so the operations below apply.
      refs.forEach(this::demotePlainExpertGroup);

      // Every operation below is a mutation on a literal value-to-group-name mapping
      // (SNamedGroupInfo), which an Expert/Asset-typed group has no equivalent of -- refuse
      // loudly rather than let the casts below throw an unexplained ClassCastException.
      if(refs.stream().anyMatch(dim ->
         dim.getNamedGroupInfo() != null && !(dim.getNamedGroupInfo() instanceof SNamedGroupInfo)))
      {
         throw new MessageException(Catalog.getCatalog().getString(
            "composer.vs.group.namedGroupNotSupported"));
      }

      // the other refs of the same column get the new grouping (see syncNamedGroup), so their
      // own manual order lists have to follow it. This reads the groups, so it must be done
      // before they are changed below.
      if(cinfo instanceof VSChartInfo && !refs.isEmpty()) {
         for(VSDimensionRef sibling : getSameColumnRefs((VSChartInfo) cinfo, refs)) {
            updateManualOrder(sibling, (SNamedGroupInfo) refs.get(0).getNamedGroupInfo(),
                              value, groupName, group);
         }
      }

      for(VSDimensionRef ref : refs) {
         SNamedGroupInfo groupInfo = (SNamedGroupInfo) ref.getNamedGroupInfo();
         updateManualOrder(ref, groupInfo, value, groupName, group);

         // Rename existing group.
         if(value.length == 1 && groupName != null) {
            List cols = groupInfo.getGroupValue(value[0]);
            groupInfo.removeGroup(value[0]);
            groupInfo.setGroupValue(group, cols);
         }
         // Ungroup. Nothing to do if the item is not a group.
         else if(group == null) {
            if(groupInfo != null && groupInfo.getGroupValue(value[0]) != null) {
               groupInfo.removeGroup(value[0]);
            }
         }
         else {
            setGroupInfo(ref, group, value);
            ref.setDataType(XSchema.STRING);
            ref.setGroupType("0");
         }

         syncDimensionRef(cinfo, ref);
      }

      if(assembly instanceof CrosstabVSAssembly) {
         final VSCrosstabInfo crosstabInfo = ((CrosstabVSAssembly) assembly).getCrosstabInfo().getVSCrosstabInfo();
         final DataRef[] aggregates = crosstabInfo.getAggregates();

         for(DataRef aggregate : aggregates) {
            if(!(aggregate instanceof VSAggregateRef)) {
               continue;
            }

            Calculator calc = ((VSAggregateRef) aggregate).getCalculator();

            if(calc != null) {
               calc.updateRefs(oldRefs, refs);
            }
         }
      }

      if(cinfo instanceof VSChartInfo) {
         new ChangeChartProcessor().syncNamedGroup((VSChartInfo) cinfo, event.isLegend());
      }

      fixVSAssembliesBinding(vs, event.getName(), oldRefs, refs);
      BindingModel binding = bfactory.createModel(assembly);
      SetVSBindingModelCommand bcommand = new SetVSBindingModelCommand(binding);
      dispatcher.sendCommand(bcommand);
      vsObjectPropertyService.editObjectProperty(
         rvs, info, event.getName(), event.getName(), linkUri, principal, dispatcher, false);

      return null;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Boolean checkVSTableTrap(@ClusterProxyKey String runtimeId, GroupFieldsEvent event,
                                   Principal principal) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      Viewsheet vs = rvs.getViewsheet();
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      String assemblyName = event.getName();
      Object data = null;

      if(box.isPresent()) {
         data = box.get().getData(assemblyName);
      }

      if(!(data instanceof TableLens lens)) {
         return false;
      }

      String groupName = event.getGroupName();

      for(int r = 0; lens.moreRows(r); r++) {
         for(int c = 0; c < lens.getColCount(); c++) {
            Object obj = lens.getObject(r, c);

            if(Tool.equals(groupName, obj)) {
               return true;
            }
         }
      }

      return false;
   }

   /**
    * Get the ref associated with this cell.
    */
   private DataRef getCellDataRef(RuntimeViewsheet rvs, CrosstabVSAssembly table, int row,
                                  int col) throws Exception
   {
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty()) {
         // VSTableService..getCrosstabCellDataRef() defaults to null so this should be safe
         return null;
      }

      String oname = table.getAbsoluteName();
      boolean detail = oname.startsWith(Assembly.DETAIL);

      if(detail) {
         oname = oname.substring(Assembly.DETAIL.length());
      }

      VSTableLens lens = box.get().getVSTableLens(oname, detail);
      TableDataPath tpath = lens.getTableDataPath(row, col);

      boolean dc = DateComparisonUtil.appliedDateComparison(table.getCrosstabInfo());

      // For dc crosstab, the row and col index is after dc, so should using runtime refs to get
      // right ref, but for group actions, it should using design ref to group, so should return
      // design ref in crosstab.
      if(dc) {
         DataRef ref = VSTableService
            .getCrosstabCellDataRef(table.getVSCrosstabInfo(), tpath, row, col, true);

         VSCrosstabInfo cinfo = table.getVSCrosstabInfo();
         DataRef[] rows = cinfo.getDesignRowHeaders();
         DataRef[] cols = cinfo.getDesignColHeaders();

         for(int r = 0; r < rows.length ; r++) {
            if(Tool.equals(ref.getName(), rows[r].getName())) {
               return rows[r];
            }
         }

         for(int c = 0; c < cols.length; c++) {
            if(Tool.equals(ref.getName(), cols[c].getName())) {
               return cols[c];
            }
         }
      }

      return VSTableService
         .getCrosstabCellDataRef(table.getVSCrosstabInfo(), tpath, row, col, false);
   }

   private TableDataPath getTablePath(RuntimeViewsheet rvs, CrosstabVSAssembly table, int row,
                                      int col) throws Exception
   {
      ViewsheetSandbox box = rvs.getViewsheetSandbox().orElseThrow(SandboxDisposedException::new);
      String oname = table.getAbsoluteName();
      boolean detail = oname.startsWith(Assembly.DETAIL);

      if(detail) {
         oname = oname.substring(Assembly.DETAIL.length());
      }

      VSTableLens lens = box.getVSTableLens(oname, detail);
      TableDataPath tpath = lens.getTableDataPath(row, col);

      return tpath;
   }

   /**
    * Get the values of the crosstab cells to be grouped
    * @param cells   list of comma separated coordinates of the selected cells
    * @param lens    the crosstab lens
    * @return
    */
   private String[] getCrosstabValues(String[] cells, TableLens lens) {
      String[] values = new String[cells.length];

      for(int i = 0; i < cells.length; i++) {
         String[] index = cells[i].split(",");
         int row = Integer.parseInt(index[0]);
         int col = Integer.parseInt(index[1]);

         values[i] = lens.getObject(row, col).toString();
      }

      return values;
   }

   /**
    * Copy the group definition to the aggregateInfo.
    */
   private void syncDimensionRef(Object cinfo, DataRef dataRef) {
      AggregateInfo ainfo = null;

      if(cinfo == null) {
         return;
      }

      if(cinfo instanceof VSChartInfo) {
         ainfo = ((VSChartInfo) cinfo).getAggregateInfo();
         ((VSChartInfo) cinfo).clearRuntime();
      }
      else if(cinfo instanceof VSCrosstabInfo) {
         ainfo = ((VSCrosstabInfo) cinfo).getAggregateInfo();
      }

      GroupRef gref = findGroupRef(ainfo, dataRef.getName());

      if(gref != null) {
         if(dataRef instanceof XDimensionRef) {
            gref.setNamedGroupInfo(((XDimensionRef) dataRef).getNamedGroupInfo());
         }
         else {
            gref.setNamedGroupInfo(((GroupRef) dataRef).getNamedGroupInfo());
         }
      }
   }

   /**
    * Turns an Expert named group that is only a plain membership list (see
    * {@link NamedGroupInfoModel#plainMembership}) back into the equivalent
    * {@link SNamedGroupInfo}, whose members are the literal labels group() stores. Any other
    * Expert group is left as is.
    */
   private void demotePlainExpertGroup(VSDimensionRef ref) {
      if(!(ref.getNamedGroupInfo() instanceof ExpertNamedGroupInfo expert)) {
         return;
      }

      NamedGroupInfoModel model = new NamedGroupInfoModel(expert);
      model.fixNamedGroupInfoModel(expert, refModelService);
      Map<String, List<Object>> membership = model.plainMembership(ref.getGroupColumnValue());

      if(membership == null) {
         return;
      }

      SNamedGroupInfo simple = new SNamedGroupInfo();

      membership.forEach((name, values) -> simple.setGroupValue(
         name, values.stream().map(Tool::getDataString).collect(Collectors.toList())));
      ref.setNamedGroupInfo(simple);
   }

   /**
    * Update group info in ref
    */
   private void setGroupInfo(VSDimensionRef ref, String group, String[] val) {
      SNamedGroupInfo groupInfo = (SNamedGroupInfo) ref.getNamedGroupInfo();

      if(groupInfo == null) {
         groupInfo = new SNamedGroupInfo();
         ref.setNamedGroupInfo(groupInfo);
      }

      List<String> value = new ArrayList<>(Arrays.asList(val));
      List<String> value0 = new ArrayList<>();
      List<String> removeGroups = new ArrayList<>();

      for(int i = value.size() - 1; i >= 0; i--) {
         List<String> arr = groupInfo.getGroupValue(value.get(i));
         boolean found = removeGroups.contains(value.get(i));

         if(found || arr != null && arr.size() > 0) {
            if(!found) {
               value0.addAll(arr);
               groupInfo.removeGroup(value.get(i));
               removeGroups.add(value.get(i));
            }

            value.remove(i);
            continue;
         }

         value0.add(value.get(i));
      }

      groupInfo.setGroupValue(group, value0);
   }

   /**
    * Get the axis and aesthetic dimension refs, other than the given ones, that are bound to the
    * same column as the given refs.
    */
   private List<VSDimensionRef> getSameColumnRefs(VSChartInfo info, List<VSDimensionRef> refs) {
      List<Object> all = new ArrayList<>();
      Collections.addAll(all, info.getXFields());
      Collections.addAll(all, info.getYFields());

      if(info.supportsGroupFields()) {
         Collections.addAll(all, info.getGroupFields());
      }

      all.add(info.getPathField());

      for(AestheticRef aesthetic : info.getAestheticRefs(false)) {
         all.add(aesthetic.getDataRef());
      }

      String name = refs.get(0).getName();

      return all.stream()
         .filter(ref -> ref instanceof VSDimensionRef)
         .map(ref -> (VSDimensionRef) ref)
         .filter(ref -> Tool.equals(name, ref.getName()))
         .filter(ref -> refs.stream().noneMatch(primary -> primary == ref))
         .collect(Collectors.toList());
   }

   /**
    * Keep the manual order list of a ref consistent with a group/ungroup/rename operation, so
    * that the items which replace others take their position in the list. A ref without a manual
    * order list is left alone.
    *
    * @param ref       the ref whose list is updated.
    * @param groupInfo the named groups before the operation, may be null.
    * @param value     the selected items.
    * @param prevName  the old group name if this is a rename, otherwise null.
    * @param group     the new group name, null to ungroup.
    */
   private void updateManualOrder(VSDimensionRef ref, SNamedGroupInfo groupInfo, String[] value,
                                  String prevName, String group)
   {
      List<?> manualOrder = ref.getManualOrderList();

      if(manualOrder == null || manualOrder.isEmpty()) {
         return;
      }

      List<String> order = manualOrder.stream()
         .map(ComposerGroupColumnsService::toOrderValue)
         .collect(Collectors.toList());

      // rename
      if(value.length == 1 && prevName != null) {
         int index = order.indexOf(value[0]);

         if(index < 0 || Tool.equals(value[0], group)) {
            return;
         }

         order.set(index, group);

         // the new name replaces a group of that name, don't list it twice
         for(int i = order.size() - 1; i >= 0; i--) {
            if(i != index && Tool.equals(order.get(i), group)) {
               order.remove(i);
            }
         }
      }
      // ungroup, the members take the place of the group
      else if(group == null) {
         List<?> members = groupInfo == null ? null : groupInfo.getGroupValue(value[0]);

         if(members == null || !order.contains(value[0])) {
            return;
         }

         String dtype = ref.getDataType();
         DefaultComparator comparator = new DefaultComparator();
         List<String> sorted = members.stream()
            .map(ComposerGroupColumnsService::toOrderValue)
            .distinct()
            .sorted((a, b) -> comparator.compare(Tool.getData(dtype, a), Tool.getData(dtype, b)))
            .collect(Collectors.toList());

         order.removeIf(item -> !Tool.equals(item, value[0]) && sorted.contains(item));
         int index = order.indexOf(value[0]);
         order.remove(index);
         order.addAll(index, sorted);
      }
      // group, add to a group or merge groups
      else {
         Set<String> replaced = Arrays.stream(value)
            .map(ComposerGroupColumnsService::toOrderValue)
            .collect(Collectors.toSet());
         // an extended group keeps its position, otherwise the group takes the place of the
         // first listed item
         int anchor = replaced.contains(group) ? order.indexOf(group) : -1;

         for(int i = 0; anchor < 0 && i < order.size(); i++) {
            if(replaced.contains(order.get(i))) {
               anchor = i;
            }
         }

         replaced.add(group);
         List<String> result = new ArrayList<>();

         for(int i = 0; i < order.size(); i++) {
            if(i == anchor) {
               result.add(group);
            }
            else if(!replaced.contains(order.get(i))) {
               result.add(order.get(i));
            }
         }

         if(anchor < 0) {
            result.add(group);
         }

         order = result;
      }

      ref.setManualOrderList(order);
   }

   /**
    * Normalize an item of a manual order list or a group. A manual order list holds null for an
    * empty value while a group holds an empty string.
    */
   private static String toOrderValue(Object value) {
      return value == null || "".equals(value) ? null : value.toString();
   }

   /**
    * Find the data ref from the specified aggregate info.
    */
   private GroupRef findGroupRef(AggregateInfo ainfo, String name) {
      for(int i = 0; ainfo != null && i < ainfo.getGroupCount(); i++) {
         GroupRef group = ainfo.getGroup(i);

         if(group.getDataRef() != null && group.getDataRef().getName().equals(name)) {
            return group;
         }
      }

      return null;
   }

   /**
    * check runtime cols for ref and if it exists try to derive the design time ref from
    * the runtime ref group column name (script)
    */
   private ChartRef findDynamicChartRef(String columnName, VSChartInfo info, ChartRef chartRef) {
      if(chartRef == null) {
         chartRef = info.getFieldByName(columnName, true);

         if(chartRef instanceof VSDimensionRef && ((VSChartDimensionRef) chartRef).isDynamic()) {
            final String val = ((VSDimensionRef) chartRef).getGroupColumnValue();
            final VSDataRef[] fields = info.getFields();

            for(VSDataRef field : fields) {
               if(field instanceof VSDimensionRef && ((VSDimensionRef) field).isDynamic()) {
                  if(Objects.equals(((VSDimensionRef) field).getGroupColumnValue(), val) &&
                     field instanceof ChartRef)
                  {
                     chartRef = (ChartRef) field;
                  }
               }
            }
         }
      }

      return chartRef;
   }

   private void fixVSAssembliesBinding(Viewsheet vs, String groupedAssembly,
                                       List<VSDimensionRef> oldRefs, List<VSDimensionRef> newRefs)
   {
      if(vs == null) {
         return;
      }

      Assembly[] assemblies = vs.getAssemblies();

      for(Assembly assembly : assemblies) {
         if(assembly instanceof DataVSAssembly) {
            SourceInfo sourceInfo = ((DataVSAssembly) assembly).getSourceInfo();

            if(sourceInfo != null && sourceInfo.getType() == XSourceInfo.VS_ASSEMBLY) {
               String source = VSUtil.getVSAssemblyBinding(sourceInfo.getSource());

               if(StringUtils.equals(groupedAssembly, source)) {
                  fixVSAssembliesBinding((DataVSAssembly) assembly, oldRefs, newRefs);
               }
            }
         }
      }
   }

   private void fixVSAssembliesBinding(DataVSAssembly assembly, List<VSDimensionRef> oldRefs,
                                       List<VSDimensionRef> newRefs)
   {
      for(int i = 0; i < oldRefs.size(); i++) {
         String oldFullName = oldRefs.get(i).getFullName();
         String oldBindRefName = oldFullName;
         String newFullName = newRefs.get(i).getFullName();
         // see DataWrapperTableLens
         String newBindRefName = newFullName.replaceAll("[()/]", "_");

         // ungroup
         if(oldRefs.get(i).isNameGroup() && oldFullName != null) {
            oldBindRefName = oldFullName.replaceAll("[()/]", "_");
         }

         if(assembly instanceof ChartVSAssembly || assembly instanceof CrosstabVSAssembly) {
            DataRef[] allBindings = null;

            if(assembly instanceof ChartVSAssembly) {
               ChartVSAssembly chartVSAssembly = (ChartVSAssembly) assembly;
               VSChartInfo vsChartInfo = chartVSAssembly.getVSChartInfo();
               allBindings = vsChartInfo.getFields();
            }
            else if(assembly instanceof CrosstabVSAssembly) {
               CrosstabVSAssembly crosstabVSAssembly = (CrosstabVSAssembly) assembly;
               VSCrosstabInfo crosstabInfo = crosstabVSAssembly.getVSCrosstabInfo();
               allBindings = (DataRef[]) ArrayUtils.addAll(allBindings, crosstabInfo.getRowHeaders());
            }

            if(allBindings == null) {
               continue;
            }

            List<VSDataRef> findRefs = getVSBindingRefs(allBindings, oldBindRefName);

            for(VSDataRef findRef : findRefs) {
               if(!(findRef instanceof VSDimensionRef)) {
                  continue;
               }

               VSDimensionRef dimensionRef = (VSDimensionRef) findRef;
               dimensionRef.setGroupColumnValue(newBindRefName);
            }
         }
         else if(assembly instanceof TableVSAssembly) {
            TableVSAssembly tableVSAssembly = (TableVSAssembly) assembly;
            TableVSAssemblyInfo tableVSInfo = ((TableVSAssemblyInfo) tableVSAssembly.getInfo());
            ColumnSelection columnSelection = tableVSInfo.getColumnSelection();
            DataRef dataRef = columnSelection.getAttribute(oldBindRefName);

            if(dataRef instanceof ColumnRef &&
               ((ColumnRef) dataRef).getDataRef() instanceof AttributeRef)
            {
               AttributeRef attributeRef = (AttributeRef) ((ColumnRef) dataRef).getDataRef();
               AttributeRef newRef = new AttributeRef(attributeRef.getEntity(), newBindRefName);
               newRef.setCaption(attributeRef.getCaption());
               newRef.setRefType(attributeRef.getRefType());
               ((ColumnRef) dataRef).setDataRef(newRef);
            }
         }
         else if(assembly instanceof CalcTableVSAssembly) {
            CalcTableVSAssembly calcTableVSAssembly = (CalcTableVSAssembly) assembly;
            CalcTableVSAssemblyInfo calcInfo = (CalcTableVSAssemblyInfo) calcTableVSAssembly.getInfo();
            List<CellBindingInfo> cells = calcInfo.getTableLayout().getCellInfos(true);
            List<CellBindingInfo> findCells = getCellBindingInfos(cells, oldBindRefName);

            for(CellBindingInfo cell : findCells) {
               cell.setValue(newBindRefName);
            }
         }
      }
   }

   private List<CellBindingInfo> getCellBindingInfos(List<CellBindingInfo> cells, String name) {
      List<CellBindingInfo> findCells = new ArrayList<>();

      for(CellBindingInfo cell : cells) {
         if(cell == null || cell.getType() != TableCellBinding.BIND_COLUMN) {
            continue;
         }

         if(cell.getValue() == name) {
            findCells.add(cell);
         }
      }

      return cells;
   }

   private List<VSDataRef> getVSBindingRefs(DataRef[] dataRefs, String name) {
      List<VSDataRef> refs = new ArrayList<>();

      for(int i = 0; i < dataRefs.length; i++) {
         DataRef dataRef = dataRefs[i];

         if(!(dataRef instanceof VSDataRef)) {
            continue;
         }

         VSDataRef vsDataRef = (VSDataRef) dataRef;

         if(vsDataRef != null && vsDataRef.getName().equals(name) ||
            vsDataRef.getFullName().equals(name))
         {
            refs.add(vsDataRef);
         }
      }

      return refs;
   }

   private final ViewsheetService viewsheetService;
   private final DataRefModelFactoryService refModelService;
   private final VSBindingService bfactory;
   private final VSObjectPropertyService vsObjectPropertyService;
}
