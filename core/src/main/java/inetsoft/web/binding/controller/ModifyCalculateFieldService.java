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

package inetsoft.web.binding.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.analytic.composition.event.VSEventUtil;
import inetsoft.cluster.*;
import inetsoft.report.*;
import inetsoft.report.composition.*;
import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.*;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.XUtil;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.CalcTableVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.uql.xmla.XMLAHandler;
import inetsoft.uql.xmla.XMLAQuery2;
import inetsoft.util.Catalog;
import inetsoft.util.Tool;
import inetsoft.util.script.ScriptEnv;
import inetsoft.web.binding.command.SetVSBindingModelCommand;
import inetsoft.web.binding.drm.CalculateRefModel;
import inetsoft.web.binding.event.ModifyCalculateFieldEvent;
import inetsoft.web.binding.event.RefreshBindingTreeEvent;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.binding.handler.VSChartHandler;
import inetsoft.web.binding.model.BindingModel;
import inetsoft.web.binding.service.VSBindingService;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.command.MessageCommand;
import inetsoft.web.viewsheet.controller.VSRefreshController;
import inetsoft.web.viewsheet.event.VSRefreshEvent;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.vswizard.command.*;
import inetsoft.web.vswizard.handler.VSWizardBindingHandler;
import inetsoft.web.vswizard.model.VSWizardConstants;
import inetsoft.web.vswizard.model.VSWizardEditModes;
import inetsoft.web.vswizard.recommender.WizardRecommenderUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@ClusterProxy
public class ModifyCalculateFieldService {
   public ModifyCalculateFieldService(
      VSBindingService bindingFactory,
      VSBindingTreeControllerServiceProxy vsBindingTreeService,
      VSChartHandler chartHandler,
      XRepository xrepository,
      VSWizardBindingHandler wizardBindingHandler,
      VSRefreshController refreshController,
      ViewsheetService viewsheetService,
      VSAssemblyInfoHandler assemblyInfoHandler,
      DataSourceRegistry dataSourceRegistry,
      QueryManagerService queryManagerService)
   {
      this.bindingFactory = bindingFactory;
      this.vsBindingTreeService = vsBindingTreeService;
      this.chartHandler = chartHandler;
      this.xrepository = xrepository;
      this.wizardBindingHandler = wizardBindingHandler;
      this.refreshController = refreshController;
      this.viewsheetService = viewsheetService;
      this.assemblyInfoHandler = assemblyInfoHandler;
      this.dataSourceRegistry = dataSourceRegistry;
      this.queryManagerService = queryManagerService;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   @ClusterWriteMethod
   public Void modifyCalculateField(@ClusterProxyKey String id, ModifyCalculateFieldEvent event,
                                    Principal principal, CommandDispatcher dispatcher,
                                    String linkUri)
      throws Exception
   {
      ViewsheetService engine = viewsheetService;
      RuntimeViewsheet rvs = engine.getViewsheet(id, principal);
      Viewsheet vs = rvs.getViewsheet();
      CalculateRef cref = event.calculateRef() == null ?
         null : (CalculateRef) event.calculateRef().createDataRef();
      String refname = event.refName();

      if(vs == null || (cref == null && refname == null)) {
         return null;
      }

      String tname = event.tableName();
      String dimtype = event.dimType();
      boolean create = event.create();
      boolean remove = event.remove();

      CalculateRef oldCalcRef = null;

      if(!create) {
         oldCalcRef = vs.getCalcField(tname, refname);

         if(oldCalcRef == null) {
            return null;
         }

         oldCalcRef = (CalculateRef) oldCalcRef.clone();
      }

      boolean rename = !create && refname != null && cref != null &&
         !refname.equals(cref.getName());
      boolean changeCalcType = !create && cref != null && oldCalcRef != null &&
         oldCalcRef.isBaseOnDetail() != cref.isBaseOnDetail();
      String oldPath = null;
      VSAssembly ass = vs.getAssembly(event.name());
      // tname becomes the source of a chart or crosstab without a source or binding info
      // below, so check a newly bound cube before anything is changed (Bug #77427)
      checkNewSource(ass, tname, principal);
      String wizardFixedTableName = tname;

      if(rename && event.wizard()) {
         wizardFixedTableName =
            wizardBindingHandler.fixTableName(vs.getBaseEntry(), ass, oldCalcRef, tname, principal);
         oldPath = wizardBindingHandler.getColumnPath(
            ((ChartVSAssembly) vs.getAssembly(event.name())).getAggregateInfo(),
            oldCalcRef, wizardFixedTableName);
      }

      // performance consider, if no change, return
      if(!remove && cref != null) {
         CalculateRef ocalc = vs.getCalcField(tname, refname == null ? cref.getName() : refname);

         if(ocalc != null) {
            if(isSameCalc(ocalc, cref)) {
               return null;
            }

            if(!Objects.equals(ocalc.getDataType(), cref.getDataType()) && event.wizard()) {
               wizardBindingHandler.calculatedRefTypeChanged(rvs, ass, ocalc, cref, dispatcher);
            }
         }
      }

      // Bug #79601: a per-row calc field on a worksheet table that has its own group/aggregate
      // never reaches the table's output columns, so any binding of it is silently dropped
      if(!remove && cref != null) {
         String problem = detailCalcOnAggregatedTableMessage(vs, tname, cref);

         if(problem != null) {
            sendErrorMessage(new IllegalArgumentException(problem), dispatcher);
            return null;
         }
      }

      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty()) {
         return null;
      }

      AssetQuerySandbox wbox = box.get().getAssetQuerySandbox();
      ScriptEnv env = wbox == null ? null : wbox.getScriptEnv();
      CalculateRef oldCalc = null;

      try {
         if(remove) {
            syncAssemblies(tname, refname, vs, rename, changeCalcType, cref, dispatcher, rvs, linkUri);
            vs.removeCalcField(tname, refname);
         }
         else {
            if(changeCalcType) {
               vs.removeCalcField(tname, refname);
            }

            // rename and change calc type maybe affect in one time. So if change calc type is not
            // support, remove it. If support, rename it.
            if(rename) {
               oldCalc = vs.getCalcField(tname, refname);
               vs.removeCalcField(tname, refname);
               vs.addCalcField(tname, cref);
               renameCalcFieldDependents(vs, tname, refname, cref.getName(),
                                         dottedBaseColumns(vs, tname));
               Assembly assembly = vs.getAssembly(event.name());

               // rename the layout before syncAssemblies re-executes assemblies, so a calc
               // table never executes against the old name
               if(assembly instanceof CalcTableVSAssembly) {
                  renameCol(((CalcTableVSAssembly) assembly).getTableLayout(),
                            refname, cref.getName());
               }

               syncAssemblies(tname, refname, vs, rename, changeCalcType, cref, dispatcher, rvs, linkUri);
            }
            // If only change calc type, not change name. Check if support or not. If not, remove it
            else if(changeCalcType) {
               syncAssemblies(tname, refname, vs, rename, changeCalcType, cref, dispatcher, rvs, linkUri);
            }

            convertUsedAggregateRef(cref, tname, vs);
            vs.addCalcField(tname, cref);
         }
      }
      catch(Exception e) {
         sendErrorMessage(e, dispatcher);
         return null;
      }

      /*if(ass == null) {
         return;
      }*/

      // refresh chart tree model event
      if(ass instanceof ChartVSAssembly) {
         ChartVSAssembly chart = (ChartVSAssembly) ass;
         VSChartInfo cinfo = chart.getVSChartInfo();
         SourceInfo srcInfo = chart.getSourceInfo();

         if(cinfo == null || srcInfo == null) {
            SourceInfo src = new SourceInfo(SourceInfo.ASSET, null, tname);
            // keep an existing info so an explicitly set chart type (e.g. radar) of a
            // source-less chart is not reset to auto
            if(cinfo == null) {
               cinfo = new DefaultVSChartInfo();
            }

            chart.setSourceInfo(src);
            chart.setVSChartInfo(cinfo);
            chart.getVSChartInfo().setAggregateInfo(new AggregateInfo());
            VSUtil.setDefaultGeoColumns(cinfo, rvs, tname);

            if(changeCalcType && cinfo instanceof VSMapInfo) {
               ((ChartVSAssembly) ass).removeGeoColumns(refname, cinfo);
            }
         }
      }
      else if(ass instanceof CrosstabVSAssembly) {
         CrosstabVSAssembly cross = (CrosstabVSAssembly) ass;
         VSCrosstabInfo cinfo = cross.getVSCrosstabInfo();
         SourceInfo srcInfo = cross.getSourceInfo();

         if(cinfo == null || srcInfo == null) {
            cinfo = new VSCrosstabInfo();
            SourceInfo src = new SourceInfo(VSUtil.isVSAssemblyBinding(tname) ?
                                               SourceInfo.VS_ASSEMBLY : SourceInfo.ASSET, null, tname);
            cross.setVSCrosstabInfo(cinfo);
            cross.setSourceInfo(src);
            cross.getVSCrosstabInfo().setAggregateInfo(new AggregateInfo());
         }
      }
      else if(ass instanceof CalcTableVSAssembly) {
         CalcTableVSAssembly calc = (CalcTableVSAssembly) ass;
         CalcTableVSAssemblyInfo calcInfo = (CalcTableVSAssemblyInfo) calc.getVSAssemblyInfo();

         if(calcInfo == null) {
            calcInfo = new CalcTableVSAssemblyInfo();
            calc.setVSAssemblyInfo(calcInfo);
         }

         try {
            AggregateInfo ainfo = createAggregateInfo(engine.getAssetRepository(), vs,
                                                      calc.getAbsoluteName(), calc.getSourceInfo(), principal);
            calcInfo.setAggregateInfo(ainfo);
         }
         catch(Exception e) {
            warnRefreshFailure(dispatcher, "refresh calc table aggregate info", tname, refname, e);
         }
      }

      // remodified other chart/crosstab aggregate info
      boolean infoChanged = false;

      if(!remove) {
         Assembly[] assembies = vs.getAssemblies();

         for(int i = 0; i < assembies.length; i++) {
            if(!(assembies[i] instanceof CubeVSAssembly)) {
               continue;
            }

            CubeVSAssembly cube = (CubeVSAssembly) assembies[i];

            if(!Tool.equals(tname, cube.getTableName())) {
               continue;
            }

            AggregateInfo ainfo = cube.getAggregateInfo();

            if(ainfo != null) {
               if(create) {
                  boolean isdim = "true".equals(dimtype) ||
                     !"false".equals(dimtype) && !VSEventUtil.isMeasure(cref);

                  if(!cref.isBaseOnDetail()) {
                     isdim = false;
                  }

                  if(isdim) {
                     ainfo.addGroup(new GroupRef(cref));
                  }
                  else {
                     ainfo.addAggregate(new AggregateRef(cref, AggregateFormula.SUM));
                  }
               }
               else {
                  AggregateRef aref = ainfo.getAggregate(oldCalc);

                  if(aref != null) {
                     aref.setDataRef(cref);
                  }

                  GroupRef gref = ainfo.getGroup(oldCalc);

                  if(gref != null) {
                     gref.setDataRef(cref);
                  }
               }

               infoChanged = true;
            }
         }
      }

      // refresh chart tree model event
      if(ass instanceof ChartVSAssembly) {
         ChartVSAssembly chart = (ChartVSAssembly) ass;

         try {
            if(changeCalcType) {
               chart.changeBindingCalcType(refname, chart.getVSChartInfo(), cref, event.wizard());
               chart.getVSChartInfo().setAggregateInfo(new AggregateInfo());
               chartHandler.fixAggregateInfo(chart.getChartInfo(), vs, null);
            }
            else {
               chartHandler.fixAggregateInfo(chart.getChartInfo(), vs, chart.getAggregateInfo());
            }
         }
         catch(Exception e) {
            warnRefreshFailure(dispatcher, "refresh chart aggregate info", tname, refname, e);
         }
      }
      else if(ass instanceof CrosstabVSAssembly) {
         CrosstabVSAssembly cross = (CrosstabVSAssembly) ass;

         try {
            TableAssembly tbl = VSEventUtil.getTableAssembly(vs, cross.getSourceInfo(),
                                                             engine.getAssetRepository(), principal);
            AggregateInfo nainfo = new AggregateInfo();

            if(changeCalcType) {
               VSEventUtil.createAggregateInfo(tbl, nainfo, null, vs, true);
            }
            else {
               VSEventUtil.createAggregateInfo(tbl, nainfo, cross.getAggregateInfo(), vs, true);
            }

            cross.getVSCrosstabInfo().setAggregateInfo(nainfo);
         }
         catch(Exception e) {
            warnRefreshFailure(dispatcher, "refresh crosstab aggregate info", tname, refname, e);
         }
      }

      if(event.wizard()) {
         // refresh wizard binding.
         dispatcher.sendCommand(new RefreshWizardTreeTriggerCommand());

         if(rename) {
            String path = wizardBindingHandler.getColumnPath(
               ((ChartVSAssembly) ass).getAggregateInfo(), cref, wizardFixedTableName);
            ReplaceColumnCommand command =
               new ReplaceColumnCommand(Arrays.asList(path), Arrays.asList(oldPath));
            dispatcher.sendCommand(command);
         }
         // editing calc field needs to fire recommand command
         else if(!remove && !changeCalcType && !create) {
            dispatcher.sendCommand(new FireRecommandCommand());
         }
      }
      else {
         RefreshBindingTreeEvent refreshBindingTreeEvent = new RefreshBindingTreeEvent();
         refreshBindingTreeEvent.setName(event.name());

         // Was VSBindingTreeController.getBinding(refreshBindingTreeEvent, principal,
         // dispatcher), which re-derives the runtime id from RuntimeViewsheetRef -- a
         // WebSocket-session-scoped bean the native Formula Editor dialog's own STOMP session
         // populates, but which a caller with no live WebSocket session (the programmatic caller surface)
         // never gets to set. That left it null, and VSBindingTreeControllerServiceProxy's own
         // cluster-affinity routing (keyed on the id) throws NullPointerException("Ouch! Argument
         // cannot be null: key") before the real method body ever runs -- confirmed live via
         // the programmatic field service, which calls this method with no session-scoped
         // RuntimeViewsheetRef bound at all. This call already has the correct, verified-live
         // runtime id in `id` (this method's own @ClusterProxyKey parameter) -- using it directly
         // is equivalent for the native flow (RuntimeViewsheetRef.getRuntimeId() and this `id`
         // are the same value there) and also correct for a session-less caller.
         vsBindingTreeService.getBinding(id, refreshBindingTreeEvent, principal, dispatcher);
      }

      boolean wizardNewVs =
         VSWizardEditModes.WIZARD_DASHBOARD.equalsIgnoreCase(event.wizardOriginalMode());

      if((!event.wizard() || event.remove() && wizardNewVs) && (infoChanged || !create)) {
         try {
            WizardRecommenderUtil.setIgnoreRefreshTempAssembly(event.wizard());
            VSRefreshEvent refresh = VSRefreshEvent.builder().confirmed(false).build();
            // Use this method's own already-live @ClusterProxyKey id instead of asking
            // VSRefreshController's STOMP-mapped overload to re-derive one from
            // RuntimeViewsheetRef -- a WebSocket-session-scoped bean a session-less caller
            // (e.g. the programmatic caller) never populates, which used to reach
            // RuntimeSheetCache.getAffinityKey as null and throw NullPointerException
            // (bug #76666). This is the same fix shape as the non-wizard binding-tree refresh
            // a few lines above (PR #4971/PCB-006).
            refreshController.refreshViewsheet(id, refresh, principal, dispatcher, linkUri);
         }
         catch(Exception e) {
            // Best-effort: this post-write refresh failing for some other reason shouldn't
            // undo the calc field mutation above, which already committed.
            warnRefreshFailure(dispatcher, "refresh the viewsheet", tname, refname, e);
         }
         finally {
            WizardRecommenderUtil.setIgnoreRefreshTempAssembly(null);
         }
      }

      if(ass != null) {
         BindingModel binding = bindingFactory.createModel(ass);
         SetVSBindingModelCommand bcommand = new SetVSBindingModelCommand(binding);
         LOG.debug("BUG76488-76485-TRACE modifyCalculateField: sending " +
            "SetVSBindingModelCommand (client will now set _loadingTree=true and send its " +
            "OWN getBinding request) assembly={} thread={} id={}",
            event.name(), Thread.currentThread().getName(), id);
         dispatcher.sendCommand(bcommand);
      }

      try {
         // check the expression valid or not
         if(!remove && cref != null &&
            !checkScriptValid(cref, tname, env, principal, dispatcher))
         {
            return null;
         }
      }
      catch(Exception e) {
         sendErrorMessage(e, dispatcher);
      }

      engine.flushRuntimeSheet(id);
      return null;
   }

   // The calc field mutation has already committed by the time any of these post-write refresh
   // steps run (see the try/catch around vs.addCalcField/removeCalcField above) -- a failure here
   // is a stale-shelf-metadata degradation, not a failed write, so the caller gets a warning
   // instead of either a false hard error or silent, unreported staleness.
   private void warnRefreshFailure(CommandDispatcher dispatcher, String step, String tname,
                                   String refname, Exception e)
   {
      LOG.warn("Failed to {} after calc field \"{}\" change on \"{}\" -- the calc field write " +
               "itself already committed", step, refname, tname, e);
      MessageCommand command = new MessageCommand();
      command.setType(MessageCommand.Type.WARNING);
      command.setMessage("The \"" + refname + "\" calc field change on \"" + tname +
         "\" was saved, but a secondary step (" + step + ") failed -- some assemblies bound " +
         "to this table may not reflect the change until the sheet is reopened.");
      dispatcher.sendCommand(command);
   }

   /**
    * Log the failure and tell the client, always with a non-null message.
    */
   private void sendErrorMessage(Exception e, CommandDispatcher dispatcher) {
      LOG.warn("Failed to modify calculated field", e);
      MessageCommand command = new MessageCommand();
      command.setMessage(e.getMessage() != null ? e.getMessage() : e.toString());
      command.setType(MessageCommand.Type.ERROR);
      dispatcher.sendCommand(command);
   }

   /**
    * Check if the assembly is one of the wizard's hidden _temp_crosstab_N probes
    * (cardinality/interval/hierarchy). They are owned by the recommender threads and
    * discarded after use, so a calc field change must not sync, apply or report them. This is
    * not gated on wizard mode because a leaked probe may have been saved into the viewsheet.
    */
   private static boolean isWizardProbe(Assembly assembly) {
      String name = assembly.getName();
      return name != null && name.startsWith(VSWizardConstants.TEMP_CROSSTAB_NAME);
   }

   private AggregateInfo createAggregateInfo(AssetRepository engine, Viewsheet vs,
                                             String name, SourceInfo sinfo, Principal principal)
   {
      TableAssembly tbl = VSEventUtil.getTableAssembly(vs, sinfo, engine, principal);

      if(tbl == null) {
         return null;
      }

      AggregateInfo nainfo = new AggregateInfo();
      // create default aggregte info, the old aggregate info is null
      VSEventUtil.createAggregateInfo(tbl, nainfo, null, vs, true);

      return nainfo;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public String getInUseAssemblies(@ClusterProxyKey String runtimeId,
                                    String tname, String refname, Principal principal)
      throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      Viewsheet vs = rvs.getViewsheet();

      if(vs == null || tname == null || refname == null) {
         return "";
      }

      Assembly[] assembies = vs.getAssemblies();

      for(int i = 0; i < assembies.length; i++) {
         if(!(assembies[i] instanceof BindableVSAssembly) || assembies[i] instanceof InputVSAssembly) {
            continue;
         }

         BindableVSAssembly bind = ((BindableVSAssembly) assembies[i]);
         String vtable = bind.getTableName();

         if(!Tool.equals(tname, vtable) || isWizardProbe(bind)) {
            continue;
         }

         List<String> list = getUsingAssemblies(bind, refname);

         if(list.size() > 0) {
            return String.join(", ", list);
         }
      }

      return "";
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public String checkTrap(@ClusterProxyKey String runtimeId, String tname,
                           String refname, String create, CalculateRefModel calc,
                           Principal principal)
      throws Exception
   {
      boolean trap = false;

      if(runtimeId == null) {
         return "false";
      }

      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      CalculateRef cref = calc == null || calc.getDataRefModel() == null
         ? null : (CalculateRef) calc.createDataRef();

      // check modelTrap?
      String oname = cref != null ? cref.getDataRef().getName() : null;
      boolean rename = !"true".equals(create) && refname != null && cref != null &&
         !refname.equals(cref.getName());

      try {
         if(rename) {
            // first change the new ref's name to check model trap
            cref.setName(refname);
         }

         if(cref != null) {
            trap = containsTrap(tname, rvs, cref);
         }
      }
      catch(Exception ex) {
         // ignore it
      }
      finally {
         if(cref != null) {
            cref.setName(oname);
         }
      }

      return trap ? "true" : "false";
   }

   /**
    * Check the script validity.
    */
   private boolean checkScriptValid(CalculateRef cref, String tname, ScriptEnv env,
                                    Principal principal, CommandDispatcher dispatcher) throws Exception
   {
      // if create an expression measure, check if the expression is valid mdx string
      if((cref.getRefType() & DataRef.CUBE_MEASURE) == DataRef.CUBE_MEASURE) {
         String source = tname;
         String cubeName = source.substring(source.lastIndexOf("/") + 1);
         String sourceName = source.substring(Assembly.CUBE_VS.length(),
                                              source.lastIndexOf("/"));

         XDataSource ds = xrepository.getDataSource(sourceName);

         XMLAHandler handler = new XMLAHandler();
         XMLAQuery2 query = new XMLAQuery2();
         query.addMeasureRef(cref);
         query.setDataSource(ds);
         query.setCube(cubeName);

         AggregateInfo agginfo = new AggregateInfo();
         AggregateRef agg = new AggregateRef(cref, AggregateFormula.NONE);
         agginfo.addAggregate(agg);
         query.setAggregateInfo(agginfo);
         handler.connect(ds, new VariableTable());
         handler.execute(query, new VariableTable(), principal, null);
      }
      else {
         ExpressionRef exp = (ExpressionRef) cref.getDataRef();
         String estr = exp.getExpression();
         boolean issql = cref.isSQL();
         String str = ExpressionRef.getSQLExpression(issql, estr);

         // neither check below finds field[''], which is legal syntax (Bug #85772)
         if(hasEmptyFieldReference(str)) {
            MessageCommand command = new MessageCommand();
            // a parameter, since a raw catalog value can't contain ''
            command.setMessage(
               Catalog.getCatalog().getString("common.emptyFieldReference", "field['']"));
            command.setType(MessageCommand.Type.ERROR);
            dispatcher.sendCommand(command);
            return false;
         }

         if(issql) {
            if(!XUtil.isSQLExpressionValid(str)) {
               MessageCommand command = new MessageCommand();
               command.setMessage(
                  Catalog.getCatalog().getString("designer.qb.query.errFound"));
               dispatcher.sendCommand(command);
               return false;
            }
         }
         else if(env != null) {
            try {
               Object script = env.compile(str);
            }
            catch(Exception ex) {
               String suggestion = env.getSuggestion(ex, null);
               String msg = "Script error: " + ex.getMessage() +
                  (suggestion != null ? "\nTo fix: " + suggestion : "") +
                  "\nScript failed:\n" + XUtil.numbering(str);
               MessageCommand command = new MessageCommand();
               command.setMessage(msg);
               command.setType(MessageCommand.Type.ERROR);
               dispatcher.sendCommand(command);
               return false;
            }
         }
      }

      // write the ok to clinet to close the editor dialog
      //command.addCommand(new MessageCommand("", MessageCommand.OK));
      return true;
   }

   /**
    * Check if the expression has a field[''] reference, outside of comments and strings.
    */
   static boolean hasEmptyFieldReference(String expression) {
      if(expression == null) {
         return false;
      }

      Matcher matcher = EMPTY_FIELD_PATTERN.matcher(expression);

      while(matcher.find()) {
         // only the field alternative has a group, the others consume comments and strings
         if(matcher.group(1) != null) {
            return true;
         }
      }

      return false;
   }

   /**
    * Get the binding vsassembly which binding to the tname source.
    */
   private void syncAssemblies(String tname, String refname, Viewsheet vs, boolean rename,
                               boolean changeCalcType, CalculateRef cref,
                               CommandDispatcher dispatcher, RuntimeViewsheet rvs,
                               String linkUri)
      throws Exception
   {
      List<BindableVSAssembly> binds = getBoundAssemblies(vs, tname);

      // pass 1: update every binding first. Applying an assembly re-executes the assemblies it
      // affects (e.g. a selection list re-executes the tables it filters); an assembly not yet
      // updated would be executed against the stale column name and have the column pruned.
      for(BindableVSAssembly bind : binds) {
         // when rename and change calc type affect on one action, fix calc type before
         // rename. So the refname will same when change calc type.
         if(rename) {
            if(changeCalcType) {
               bind.changeCalcType(refname, cref);
            }

            bind.renameBindingCol(refname, cref.getName());
         }
         else if(changeCalcType) {
            bind.changeCalcType(refname, cref);
         }
         else {
            bind.removeBindingCol(refname);
         }
      }

      // pass 2: apply (and re-execute) with the fully updated info
      for(BindableVSAssembly bind : binds) {
         assemblyInfoHandler.apply(rvs, bind.getVSAssemblyInfo().clone(), viewsheetService,
                                   false, false, false, false, dispatcher, null, null,
                                   linkUri, null);
      }
   }

   /**
    * The binding assemblies (inputs and wizard probes excluded) that read from table
    * {@code tname}, i.e. the ones a calc field change on that table is synced into.
    */
   private static List<BindableVSAssembly> getBoundAssemblies(Viewsheet vs, String tname) {
      Assembly[] assembies = vs.getAssemblies();
      List<BindableVSAssembly> binds = new ArrayList<>();

      for(int i = 0; i < assembies.length; i++) {
         if(!(assembies[i] instanceof BindableVSAssembly) ||
            assembies[i] instanceof InputVSAssembly)
         {
            continue;
         }

         BindableVSAssembly bind = ((BindableVSAssembly) assembies[i]);
         String vtable = bind.getTableName();

         if(!Tool.equals(tname, vtable) || isWizardProbe(bind)) {
            continue;
         }

         binds.add(bind);
      }

      return binds;
   }

   /**
    * The names of the assemblies on {@code tname} that would lose a binding of calc field
    * {@code refname} if it were changed to {@code newRef}. A calc type flip (detail to aggregate or
    * back) removes the field from every binding that cannot carry it over -- a crosstab or table
    * simply drops it, a chart keeps it when its style supports both -- and the native Formula
    * Editor tells the user so first. The change is tried on a copy of each assembly, exactly as
    * {@link #syncAssemblies} will apply it, so the answer is what would really happen rather than
    * a guess by assembly type.
    */
   public static List<String> findBindingsLostOnCalcTypeChange(Viewsheet vs, String tname,
                                                               String refname, CalculateRef newRef)
   {
      List<String> lost = new ArrayList<>();

      for(BindableVSAssembly bind : getBoundAssemblies(vs, tname)) {
         try {
            int before = countBindings(bind, refname);

            if(before == 0) {
               continue;
            }

            BindableVSAssembly copy = (BindableVSAssembly) bind.clone();
            copy.changeCalcType(refname, newRef);

            if(countBindings(copy, refname) >= before) {
               continue;
            }
         }
         catch(Exception e) {
            // could not simulate it: report the assembly rather than let it be changed unseen
            LOG.warn("Could not simulate the calc type change of \"{}\" on assembly \"{}\"",
                     refname, bind.getName(), e);
         }

         lost.add(bind.getName());
      }

      return lost;
   }

   /**
    * The chart fields that a calc type flip of {@code refname} to {@code newRef} would replace
    * with a different field although the per-binding count
    * {@link #findBindingsLostOnCalcTypeChange} compares does not drop. {@link
    * ChartVSAssembly#changeCalcType} swaps the WHOLE ref for a fresh one of the flipped field
    * wherever the field is bound, including as the second column of a two-column aggregate
    * (Correlation), as the first column of one (the formula and second column are lost), as a
    * dimension's ranking / sort-by measure, and on the colour/shape/size/text (and relation node)
    * channels, chart-wide or per measure on a multi-style chart. Each entry reads
    * {@code chart 'C' y field 'Correlation(A, F)' (F was its second column) became 'F'}, or
    * {@code was removed} when no field takes its slot. The real change is tried on a copy and the
    * refs that used the field are compared before and after, so the answer is what
    * {@link #syncAssemblies} will really do rather than a list of shelves.
    */
   public static List<String> findChartFieldsReplacedOnCalcTypeChange(Viewsheet vs, String tname,
                                                                      String refname,
                                                                      CalculateRef newRef)
   {
      List<String> replaced = new ArrayList<>();

      for(BindableVSAssembly bind : getBoundAssemblies(vs, tname)) {
         if(!(bind instanceof ChartVSAssembly) ||
            ((ChartVSAssembly) bind).getVSChartInfo() == null)
         {
            continue;
         }

         try {
            ChartVSAssembly copy = (ChartVSAssembly) bind.clone();
            copy.changeCalcType(refname, newRef);
            VSChartInfo before = ((ChartVSAssembly) bind).getVSChartInfo();
            VSChartInfo after = copy.getVSChartInfo();

            for(String axis : new String[] { "x", "y", "group" }) {
               List<DataRef> brefs = chartAxisFields(before, axis);
               List<DataRef> arefs = chartAxisFields(after, axis);

               for(int i = 0; i < brefs.size(); i++) {
                  DataRef ref = brefs.get(i);
                  String key = replacedKey(ref);

                  if(fieldUse(ref, refname) == null ||
                     arefs.stream().anyMatch(a -> key.equals(replacedKey(a))))
                  {
                     continue;
                  }

                  replaced.add(replacedEntry(bind.getName(), axis + " field", ref, refname,
                                             arefs.size() == brefs.size() ? arefs.get(i) : null));
               }
            }

            Map<String, DataRef> baes = aestheticFields(before, "");
            Map<String, DataRef> aaes = aestheticFields(after, "");

            if(before.isMultiStyles()) {
               for(ChartRef measure : before.getBindingRefs(false)) {
                  if(measure instanceof ChartAggregateRef) {
                     baes.putAll(aestheticFields((ChartBindable) measure,
                                                 replacedKey(measure)));
                  }
               }

               for(ChartRef measure : after.getBindingRefs(false)) {
                  if(measure instanceof ChartAggregateRef) {
                     aaes.putAll(aestheticFields((ChartBindable) measure,
                                                 replacedKey(measure)));
                  }
               }
            }

            for(Map.Entry<String, DataRef> e : baes.entrySet()) {
               DataRef ref = e.getValue();
               DataRef nref = aaes.get(e.getKey());

               if(fieldUse(ref, refname) == null ||
                  (nref != null && replacedKey(ref).equals(replacedKey(nref))))
               {
                  continue;
               }

               String channel = e.getKey().substring(e.getKey().indexOf('|') + 1);
               replaced.add(replacedEntry(bind.getName(), channel + " channel field", ref,
                                          refname, nref));
            }
         }
         catch(Exception e) {
            LOG.warn("Could not simulate the calc type change of \"{}\" on chart \"{}\"",
                     refname, bind.getName(), e);
         }
      }

      return replaced;
   }

   private static String replacedEntry(String chart, String where, DataRef ref, String refname,
                                       DataRef nref)
   {
      String text = describeChartRef(ref);
      String entry = "chart '" + chart + "' " + where + " '" + text + "' (" + refname +
         " was its " + fieldUse(ref, refname) + ") ";

      if(nref == null) {
         return entry + "was removed";
      }

      String ntext = describeChartRef(nref);
      return entry + "became '" + ntext + "'" +
         (ntext.equals(text) ? " (" + kind(nref) + ")" : "");
   }

   /** The colour/shape/size/text and relation node channel refs of {@code bindable}. */
   private static Map<String, DataRef> aestheticFields(ChartBindable bindable, String owner) {
      Map<String, DataRef> fields = new LinkedHashMap<>();
      putAesthetic(fields, owner + "|color", bindable.getColorField());
      putAesthetic(fields, owner + "|shape", bindable.getShapeField());
      putAesthetic(fields, owner + "|size", bindable.getSizeField());
      putAesthetic(fields, owner + "|text", bindable.getTextField());

      if(bindable instanceof RelationChartInfo) {
         RelationChartInfo rinfo = (RelationChartInfo) bindable;
         putAesthetic(fields, owner + "|node color", rinfo.getNodeColorField());
         putAesthetic(fields, owner + "|node size", rinfo.getNodeSizeField());
      }

      return fields;
   }

   private static void putAesthetic(Map<String, DataRef> fields, String key, Object aesthetic) {
      if(aesthetic instanceof AestheticRef && ((AestheticRef) aesthetic).getDataRef() != null) {
         fields.put(key, ((AestheticRef) aesthetic).getDataRef());
      }
   }

   private static String kind(DataRef ref) {
      return ref instanceof VSDimensionRef ? "dimension" : "measure";
   }

   /**
    * What identifies a field for the before/after comparison: what it would lose if replaced, i.e.
    * its column, aggregate formula, second column and a dimension's ranking / sort-by measure. The
    * dimension / measure kind is NOT part of it: the real flip re-types a plain bound field to the
    * kind the user asked for, which is the requested change and loses nothing.
    */
   private static String replacedKey(DataRef ref) {
      String key = describeChartRef(ref);

      if(ref instanceof VSDimensionRef) {
         VSDimensionRef dref = (VSDimensionRef) ref;
         String rank = dref.getRankingColValue();
         String sort = dref.getSortByColValue();
         key += (rank == null || rank.isEmpty() ? "" : "|rank:" + rank) +
            (sort == null || sort.isEmpty() ? "" : "|sort:" + sort);
      }

      return key;
   }

   private static List<DataRef> chartAxisFields(VSChartInfo info, String axis) {
      List<DataRef> refs = new ArrayList<>();
      int count = "x".equals(axis) ? info.getXFieldCount()
         : "y".equals(axis) ? info.getYFieldCount() : info.getGroupFieldCount();

      for(int i = 0; i < count; i++) {
         refs.add("x".equals(axis) ? info.getXField(i)
                     : "y".equals(axis) ? info.getYField(i) : info.getGroupField(i));
      }

      return refs;
   }

   /**
    * How {@code ref} uses {@code name} (the way the real calc type change matches it), or null.
    */
   private static String fieldUse(DataRef ref, String name) {
      if(ref instanceof VSAggregateRef) {
         VSAggregateRef aref = (VSAggregateRef) ref;

         if(VSUtil.matchRefName(aref.getColumnValue(), name)) {
            return "column";
         }

         if(VSUtil.matchRefName(aref.getSecondaryColumnValue(), name)) {
            return "second column";
         }
      }
      else if(ref instanceof VSDimensionRef) {
         VSDimensionRef dref = (VSDimensionRef) ref;

         if(VSUtil.matchRefName(dref.getGroupColumnValue(), name)) {
            return "column";
         }

         if(VSUtil.matchRefName(dref.getRankingColValue(), name)) {
            return "ranking measure";
         }

         if(VSUtil.matchRefName(dref.getSortByColValue(), name)) {
            return "sort-by measure";
         }
      }
      else if(ref != null && VSUtil.matchRefName(ref.getName(), name)) {
         return "column";
      }

      return null;
   }

   private static String describeChartRef(DataRef ref) {
      if(ref instanceof VSAggregateRef) {
         VSAggregateRef aref = (VSAggregateRef) ref;
         String formula = aref.getFormulaValue();
         String second = aref.getSecondaryColumnValue();

         if(formula == null || formula.isEmpty() || "none".equalsIgnoreCase(formula)) {
            return aref.getColumnValue();
         }

         return formula + "(" + aref.getColumnValue() +
            (second == null || second.isEmpty() ? "" : ", " + second) + ")";
      }
      else if(ref instanceof VSDimensionRef) {
         return ((VSDimensionRef) ref).getGroupColumnValue();
      }

      return ref.getName();
   }

   /**
    * How many of the assembly's bound refs use {@code name}, counted where a calc type change
    * removes them: a crosstab's and a chart's design-time shelves. The refs
    * {@code getAllBindingRefs} reports for those are their runtime ones, which a design-time
    * removal does not touch, so counting them would see nothing lost for an executed assembly.
    */
   private static int countBindings(BindableVSAssembly bind, String name) {
      List<DataRef> refs = new ArrayList<>();

      if(bind instanceof CrosstabVSAssembly) {
         VSCrosstabInfo info = ((CrosstabVSAssembly) bind).getVSCrosstabInfo();

         if(info != null) {
            for(DataRef[] shelf : new DataRef[][] { info.getDesignAggregates(),
                                                    info.getDesignColHeaders(),
                                                    info.getDesignRowHeaders() })
            {
               if(shelf != null) {
                  refs.addAll(Arrays.asList(shelf));
               }
            }
         }
      }
      else if(bind instanceof ChartVSAssembly) {
         VSChartInfo info = ((ChartVSAssembly) bind).getVSChartInfo();
         DataRef[] fields = info == null ? null : info.getFields();

         if(fields != null) {
            refs.addAll(Arrays.asList(fields));
         }
      }
      else {
         refs.addAll(Arrays.asList(bind.getAllBindingRefs()));
      }

      return (int) refs.stream().filter(ref -> ref != null && isUsed(ref, name)).count();
   }
   private List<String> getUsingAssemblies(BindableVSAssembly bind, String refname) {
      DataRef[] refs = bind.getAllBindingRefs();
      List<String> usingAssemblies = new ArrayList<>();

      for(int j = 0; j < refs.length; j++) {
         if(isUsed(refs[j], refname)) {
            if(bind instanceof AbstractVSAssembly) {
               String aname = bind.getName();

               if(!usingAssemblies.contains(aname)) {
                  usingAssemblies.add(aname);
               }
            }
         }
      }

      return usingAssemblies;
   }

   /**
    * Check the ref used the oldname represent dataref.
    */
   private static boolean isUsed(DataRef ref, String oldname){
      if(Tool.equals(ref.getName(), oldname)) {
         return true;
      }

      if(ref instanceof VSAggregateRef) {
         VSAggregateRef aref = (VSAggregateRef) ref;
         return Tool.equals(aref.getSecondaryColumnValue(), oldname) ||
            Tool.equals(aref.getColumnValue(), oldname);
      }
      else if(ref instanceof VSDimensionRef) {
         VSDimensionRef dref = (VSDimensionRef) ref;
         return Tool.equals(dref.getGroupColumnValue(), oldname);
      }

      return false;
   }

   /**
    * Convert the cref used auto create aggregate ref to user create
    * aggregate ref, for example, gauge binding to sum(price),
    * agg calc use it, then delelte the gauge, the agg calc become invalid.
    *
    * <p>A ref that is already persisted is left where it is: {@link Viewsheet#addAggrField}
    * removes a matching ref and appends it, so re-adding would reorder the serialized list.
    */
   public static void convertUsedAggregateRef(CalculateRef calc, String tname, Viewsheet vs) {
      if(!calc.isBaseOnDetail()) {
         AggregateRef[] all = VSUtil.getAggregates(vs, tname, true);
         ExpressionRef eref = (ExpressionRef) calc.getDataRef();
         String exstr = eref.getExpression();
         List<String> matchs = new ArrayList<>();
         List<AggregateRef> aggs = VSUtil.findAggregate(all, matchs, exstr);
         AggregateRef[] persisted = vs.getAggrFields(tname);

         for(AggregateRef aref : aggs) {
            boolean present = false;

            if(persisted != null) {
               for(AggregateRef p : persisted) {
                  if(aref.equalsContent(p)) {
                     present = true;
                     break;
                  }
               }
            }

            if(!present) {
               vs.addAggrField(tname, aref);
            }
         }
      }
   }

   /**
    * Persist, for every table that has an aggregate calc field, the aggregates those calc fields
    * read ({@code field['Sum(Total)']}) while some assembly is still bound to them. They are
    * otherwise resolved only from live bindings, so removing the last binder leaves the calc
    * field with nothing to compute from. Tables without an aggregate calc field cost nothing.
    */
   public static void persistUsedAggregateRefs(Viewsheet vs) {
      for(String table : new ArrayList<>(vs.getCalcFieldSources())) {
         CalculateRef[] calcs = vs.getCalcFields(table);

         if(calcs == null) {
            continue;
         }

         for(CalculateRef calc : calcs) {
            if(!calc.isBaseOnDetail() && !calc.isSQL() &&
               calc.getDataRef() instanceof ExpressionRef)
            {
               convertUsedAggregateRef(calc, table, vs);
            }
         }
      }
   }

   /**
    * Point everything that referenced a renamed calc field by name at its new name: the other
    * calc fields on the same table whose expression references it (e.g.
    * {@code field['Sum(Net Sales)']}), and the aggregate fields {@link #convertUsedAggregateRef}
    * auto-created for them. Left alone, a dependent calc field silently evaluates the old
    * reference as null, and its orphaned aggregate field no longer matches any bound column.
    */
   static void renameCalcFieldDependents(Viewsheet vs, String tname, String oname,
                                         String nname)
   {
      renameCalcFieldDependents(vs, tname, oname, nname, Collections.emptySet());
   }

   /**
    * @param dottedBaseColumns the base columns of the table whose names contain a '.'.
    */
   static void renameCalcFieldDependents(Viewsheet vs, String tname, String oname,
                                         String nname, Collection<String> dottedBaseColumns)
   {
      CalculateRef[] calcs = vs.getCalcFields(tname);

      if(calcs != null) {
         // a case-different reference is judged against calc fields; a dotted base column is also
         // an exact name, so field['X.Vat'] reading it is not a table-prefixed read of calc 'Vat'
         Set<String> otherNames = new HashSet<>(dottedBaseColumns);

         for(CalculateRef calc : calcs) {
            if(!Tool.equals(calc.getName(), oname) && !Tool.equals(calc.getName(), nname)) {
               otherNames.add(calc.getName());
            }
         }

         for(CalculateRef calc : calcs) {
            if(Tool.equals(calc.getName(), nname) ||
               !(calc.getDataRef() instanceof ExpressionRef))
            {
               continue;
            }

            ExpressionRef eref = (ExpressionRef) calc.getDataRef();
            String exp = eref.getExpression();
            String nexp = VSUtil.renameCalcFieldReference(exp, oname, nname, otherNames);

            if(!Objects.equals(exp, nexp)) {
               eref.setExpression(nexp);
            }
         }
      }

      renameAggregateRefs(vs.getAggrFields(tname), oname, nname);
   }

   /**
    * The names of the base worksheet table's columns that contain a '.', best effort: an
    * unresolvable table just yields none.
    */
   private static Set<String> dottedBaseColumns(Viewsheet vs, String tname) {
      Set<String> names = new HashSet<>();

      try {
         Worksheet ws = vs.getBaseWorksheet();

         if(ws == null) {
            return names;
         }

         for(Assembly wass : ws.getAssemblies()) {
            if(wass instanceof TableAssembly && Tool.equals(wass.getName(), tname)) {
               ColumnSelection cols = ((TableAssembly) wass).getColumnSelection(true);

               for(int i = 0; i < cols.getAttributeCount(); i++) {
                  String name = cols.getAttribute(i).getName();

                  if(name != null && name.indexOf('.') >= 0) {
                     names.add(name);
                  }
               }
            }
         }
      }
      catch(Exception e) {
         LOG.debug("Failed to read the base columns of \"{}\"", tname, e);
      }

      return names;
   }

   private static void renameAggregateRefs(AggregateRef[] arefs, String oname, String nname) {
      if(arefs == null) {
         return;
      }

      for(AggregateRef aref : arefs) {
         DataRef ref = renamedAttribute(aref.getDataRef(), oname, nname);

         if(ref != null) {
            aref.setDataRef(ref);
         }

         DataRef ref2 = renamedAttribute(aref.getSecondaryColumn(), oname, nname);

         if(ref2 != null) {
            aref.setSecondaryColumn(ref2);
         }
      }
   }

   /**
    * @return a plain attribute ref named {@code nname} when {@code ref} is the stored reference
    *         to the old calc field name, or {@code null} to leave {@code ref} unchanged.
    */
   private static DataRef renamedAttribute(DataRef ref, String oname, String nname) {
      if(ref instanceof ColumnRef && ((ColumnRef) ref).getDataRef() instanceof AttributeRef) {
         DataRef nbase = renamedAttribute(((ColumnRef) ref).getDataRef(), oname, nname);

         if(nbase == null) {
            return null;
         }

         ColumnRef ncol = (ColumnRef) ref.clone();
         ncol.setDataRef(nbase);
         return ncol;
      }

      if(!(ref instanceof AttributeRef) || !Tool.equals(ref.getAttribute(), oname)) {
         return null;
      }

      AttributeRef nref = new AttributeRef(null, nname);
      nref.setDataType(ref.getDataType());
      return nref;
   }

   // rename column bound to cells
   private void renameCol(TableLayout layout, String oname, String nname) {
      List<TableCellBinding> cells = LayoutTool.getTableCellBindings(layout, 0);

      for(TableCellBinding cell : cells) {
         if(oname.equals(cell.getValue())) {
            cell.setValue(nname);
         }
      }
   }

   /**
    * Check the two calculateref is the same or not.
    */
   private boolean isSameCalc(CalculateRef ref1, CalculateRef ref2) {
      if(ref1 == null) {
         return ref2 == null;
      }

      if(!ref1.equals(ref2)) {
         return false;
      }

      ExpressionRef eref1 = (ExpressionRef) ref1.getDataRef();
      ExpressionRef eref2 = (ExpressionRef) ref2.getDataRef();

      return ref1.isSQL() == ref2.isSQL() && ref1.isBaseOnDetail() == ref2.isBaseOnDetail() &&
         Tool.equals(ref1.getDataType(), ref2.getDataType()) &&
         eref1.equalsContent(eref2);
   }

   /**
    * Get model trap command if needed.
    */
   private boolean containsTrap(String tname, RuntimeViewsheet rvs, CalculateRef cref) {
      Viewsheet vs = rvs.getViewsheet();

      if(vs == null) {
         return false;
      }

      VSModelTrapContext mtc = new VSModelTrapContext(rvs, dataSourceRegistry, true);
      AbstractModelTrapContext.TrapInfo trapInfo = mtc.checkCalcTrap(tname, cref);

      if(trapInfo.showWarning()) {
         return true;
      }

      return false;
   }

   /**
    * Explains why a per-row (baseOnDetail) calc field cannot be put on a worksheet table that has
    * its own group/aggregate, or null if it can. The table's output columns are only its groups
    * and aggregates, so the calc column never reaches the viewsheet and every binding of it is
    * silently dropped. A table without an aggregate of its own (including a mirror of a grouped
    * table), a crosstab-mode aggregate, a logical model table and a non-table source are not
    * affected (Bug #79601).
    */
   static String detailCalcOnAggregatedTableMessage(Viewsheet vs, String tname, CalculateRef cref) {
      if(cref == null || !cref.isBaseOnDetail() || tname == null) {
         return null;
      }

      Worksheet ws = vs.getBaseWorksheet();
      Assembly wass = ws == null ? null : ws.getAssembly(tname);

      if(!(wass instanceof AbstractTableAssembly table) || wass instanceof BoundTableAssembly) {
         return null;
      }

      AggregateInfo ainfo = table.getAggregateInfo();

      if(ainfo == null || ainfo.isEmpty() || table.isCrosstab()) {
         return null;
      }

      return "Calc field '" + cref.getName() + "' is per-row (baseOnDetail:true), but table '" +
         tname + "' has its own group/aggregate in the worksheet, so a per-row calc field would " +
         "be silently dropped from anything bound to it. Add an expression column in the " +
         "worksheet before the grouping and aggregate that column instead; or, for an " +
         "aggregate-level calc field that applies to the already-grouped values, use " +
         "baseOnDetail:false.";
   }

   /**
    * Checks the table that is set as the source of a chart or crosstab that has no source
    * or binding info yet, as {@link QueryManagerService#checkCubeTableReadPermission} does.
    * An unchanged source is not checked (Bug #77427).
    */
   private void checkNewSource(VSAssembly assembly, String tname, Principal principal) {
      SourceInfo srcInfo;
      boolean noInfo;

      if(assembly instanceof ChartVSAssembly chart) {
         srcInfo = chart.getSourceInfo();
         noInfo = chart.getVSChartInfo() == null;
      }
      else if(assembly instanceof CrosstabVSAssembly cross) {
         srcInfo = cross.getSourceInfo();
         noInfo = cross.getVSCrosstabInfo() == null;
      }
      else {
         return;
      }

      if(noInfo || srcInfo == null) {
         queryManagerService.checkNewCubeTableReadPermission(
            tname, srcInfo == null ? null : srcInfo.getSource(), principal);
      }
   }

   private final VSBindingService bindingFactory;
   private final VSBindingTreeControllerServiceProxy vsBindingTreeService;
   private final VSRefreshController refreshController;
   private final VSChartHandler chartHandler;
   private final XRepository xrepository;
   private final ViewsheetService viewsheetService;
   private final VSWizardBindingHandler wizardBindingHandler;
   private final VSAssemblyInfoHandler assemblyInfoHandler;
   private final DataSourceRegistry dataSourceRegistry;
   private final QueryManagerService queryManagerService;

   // the string alternatives are unrolled so that a long literal doesn't overflow the stack
   private static final Pattern EMPTY_FIELD_PATTERN = Pattern.compile(
      "//[^\\n]*+" +
      "|/\\*[\\s\\S]*?\\*/" +
      "|(?<![\\w$.])field\\s*\\[\\s*(['\"`])\\1\\s*\\]" +
      "|'[^'\\\\\\n]*+(?:\\\\.[^'\\\\\\n]*+)*+'" +
      "|\"[^\"\\\\\\n]*+(?:\\\\.[^\"\\\\\\n]*+)*+\"" +
      "|`[^`\\\\]*+(?:\\\\[\\s\\S][^`\\\\]*+)*+`");

   private static final Logger LOG = LoggerFactory.getLogger(ModifyCalculateFieldService.class);
}
