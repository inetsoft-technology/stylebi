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
import inetsoft.report.Presenter;
import inetsoft.report.TableDataPath;
import inetsoft.report.bean.BeanUtil;
import inetsoft.report.composition.*;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.internal.*;
import inetsoft.report.internal.table.PresenterRef;
import inetsoft.report.painter.Bar2Presenter;
import inetsoft.report.painter.BarPresenter;
import inetsoft.report.painter.BulletGraphPresenter;
import inetsoft.report.painter.ButtonPresenter;
import inetsoft.report.painter.ImagePresenter;
import inetsoft.report.painter.ModernAutoDefault;
import inetsoft.util.Catalog;
import inetsoft.web.composer.vs.PresenterValueHint;
import inetsoft.report.painter.ShadowPresenter;
import inetsoft.report.painter.TrafficLightPresenter;
import inetsoft.report.painter.PresenterPainter;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.CalcTableVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.uql.viewsheet.vslayout.*;
import inetsoft.util.Tool;
import inetsoft.web.adhoc.model.FontInfo;
import inetsoft.web.composer.model.vs.*;
import inetsoft.web.composer.vs.command.AddLayoutObjectCommand;
import inetsoft.web.composer.vs.controller.VSLayoutService;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.awt.*;
import java.beans.PropertyDescriptor;
import java.security.Principal;
import java.util.*;
import java.util.List;

@Service
@ClusterProxy
public class PresenterPropertyDialogService {

   public PresenterPropertyDialogService(ViewsheetService viewsheetService,
                                         CoreLifecycleService coreLifecycleService,
                                         VSObjectModelFactoryService objectModelService,
                                         VSLayoutService vsLayoutService,
                                         ImagePreviewPaneService imagePreviewPaneService)
   {
      this.viewsheetService = viewsheetService;
      this.coreLifecycleService = coreLifecycleService;
      this.objectModelService = objectModelService;
      this.vsLayoutService = vsLayoutService;
      this.imagePreviewPaneService = imagePreviewPaneService;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public PresenterPropertyDialogModel getPresenterPropertyDialogModel(@ClusterProxyKey String runtimeId,
                                                                       String objectId, int row, int col,
                                                                       String presenter, boolean layout,
                                                                       int layoutRegion, Principal principal) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(Tool.byteDecode(runtimeId), principal);
      Viewsheet viewsheet = rvs.getViewsheet();
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();
      VSAssembly assembly;
      Presenter pr;
      PresenterRef ref;

      if(layout) {
         PrintLayout printLayout = viewsheet.getLayoutInfo().getPrintLayout();
         VSAssemblyLayout layoutAssembly =
            vsLayoutService.findAssemblyLayout(printLayout, objectId, layoutRegion)
               .orElse(null);

         if(!(layoutAssembly instanceof VSEditableAssemblyLayout)) {
            return null;
         }

         assembly = new TextVSAssembly(viewsheet, layoutAssembly.getName());
         assembly.setVSAssemblyInfo(((VSEditableAssemblyLayout) layoutAssembly).getInfo());
      }
      else {
         assembly = (VSAssembly) viewsheet.getAssembly(objectId);
      }

      if(box.isPresent() && assembly instanceof TableDataVSAssembly) {
         TableDataVSAssembly table = (TableDataVSAssembly) assembly;
         FormatInfo info = table.getVSAssemblyInfo().getFormatInfo();
         String oname = table.getAbsoluteName();
         boolean detail = oname.startsWith(Assembly.DETAIL);

         if(detail) {
            oname = oname.substring(Assembly.DETAIL.length());
         }

         VSTableLens lens = box.get().getVSTableLens(oname, detail);
         TableDataPath path = getTableDataPath(row, col, rvs, table ,lens);
         Object data = lens.getObject(row, col);
         VSCompositeFormat format = info.getFormat(path, false);
         ref = format.getPresenterValue();

         if(ref == null) {
            ref = new PresenterRef(presenter);
            format.getUserDefinedFormat().setPresenterValue(ref);
         }

         if(data instanceof PresenterPainter) {
            PresenterPainter painter = (PresenterPainter) data;
            pr = painter.getPresenter();

            // the table fills in a modern default color on a presenter that has none, and the
            // dialog reads its values off this presenter, so pressing OK would save that default
            // as the author's choice. A fresh one shows only what the author stored.
            if(pr instanceof BarPresenter || pr instanceof Bar2Presenter ||
               pr instanceof BulletGraphPresenter || pr instanceof TrafficLightPresenter ||
               pr instanceof ButtonPresenter || pr instanceof ShadowPresenter)
            {
               pr = ref.createPresenter();
            }
         }
         else {
            pr = ref.createPresenter();
         }
      }
      else if(assembly instanceof TextVSAssembly) {
         TextVSAssembly text = (TextVSAssembly) assembly;
         VSCompositeFormat format = text.getVSAssemblyInfo().getFormat();
         ref = format.getPresenterValue();

         if(ref == null) {
            ref = new PresenterRef(presenter);
            format.getUserDefinedFormat().setPresenter(ref);
         }

         pr = ref.createPresenter();
      }
      else {
         return null;
      }

      // a modern table scales a bar or bullet graph to the data unless the author set it either way,
      // so the dialog shows it ticked and pressing OK keeps what is drawn
      if(isModernTableCell(assembly)) {
         ModernAutoDefault.apply(pr);

         // a modern table draws its own down color for a bar with no negative color of the author's,
         // so the dialog shows the field empty and pressing OK stores nothing, instead of the
         // class default maroon the table never draws. Only the fresh presenter is changed here.
         if(pr instanceof Bar2Presenter && ref.getParameter("negativeColor") == null &&
            Bar2Presenter.DEFAULT_NEGATIVE_COLOR.equals(((Bar2Presenter) pr).getNegativeColor()))
         {
            ((Bar2Presenter) pr).setNegativeColor(null);
         }
      }

      PropertyDescriptor[] descs = ref.getPropertyDescriptors();
      List<PresenterDescriptorModel> descriptors = new ArrayList<>();

      for(PropertyDescriptor desc : descs) {
         try {
            Object paramValue = ref.getParameter(desc.getName());
            PresenterDescriptorModel model = getDescriptorModel(rvs, desc, pr, paramValue);
            descriptors.add(model);
         }
         catch(Exception ex) {
            LOG.error("generate property '{}' for presenter '{}' error", desc, presenter, ex);
         }
      }

      // the Image hint is shown for a modern assembly only; a classic one keeps the dialog as it was
      String hint = PresenterValueHint.of(pr, isModernAssembly(assembly));

      return PresenterPropertyDialogModel.builder()
         .descriptors(descriptors)
         .presenter(presenter)
         .description(hint == null ? null : Catalog.getCatalog().getString(hint))
         .build();
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void setPresenterDialogModel(@ClusterProxyKey String runtimeId, String objectId, int row,
                                       int col, boolean layout, int layoutRegion,
                                       PresenterPropertyDialogModel model, String linkUri,
                                       Principal principal, CommandDispatcher commandDispatcher) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      Viewsheet viewsheet = rvs.getViewsheet();
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();
      VSAssembly assembly;
      VSAssemblyLayout layoutAssembly = null;
      PresenterRef ref;

      if(layout) {
         PrintLayout printLayout = viewsheet.getLayoutInfo().getPrintLayout();
         layoutAssembly =
            vsLayoutService.findAssemblyLayout(printLayout, objectId, layoutRegion)
               .orElse(null);

         if(!(layoutAssembly instanceof VSEditableAssemblyLayout)) {
            return null;
         }

         assembly = new TextVSAssembly(viewsheet, layoutAssembly.getName());
         assembly.setVSAssemblyInfo(((VSEditableAssemblyLayout) layoutAssembly).getInfo());
      }
      else {
         assembly = viewsheet.getAssembly(objectId);
      }

      if(box.isPresent() && assembly instanceof TableDataVSAssembly) {
         TableDataVSAssembly table = (TableDataVSAssembly) assembly;
         FormatInfo info = table.getVSAssemblyInfo().getFormatInfo();
         String oname = table.getAbsoluteName();
         boolean detail = oname.startsWith(Assembly.DETAIL);

         if(detail) {
            oname = oname.substring(Assembly.DETAIL.length());
         }

         VSTableLens lens = box.get().getVSTableLens(oname, detail);
         TableDataPath path = getTableDataPath(row, col, rvs, table ,lens);
         VSCompositeFormat format = info.getFormat(path, false);
         ref = format.getPresenterValue();

         if(ref == null) {
            ref = new PresenterRef(model.presenter());
            format.getUserDefinedFormat().setPresenterValue(ref);
         }
      }
      else if(assembly instanceof TextVSAssembly) {
         TextVSAssembly text = (TextVSAssembly) assembly;
         VSCompositeFormat format = text.getVSAssemblyInfo().getFormat();
         ref = format.getUserDefinedFormat().getPresenterValue();
      }
      else {
         return null;
      }

      PropertyDescriptor[] descs = ref.getPropertyDescriptors();
      List<PresenterDescriptorModel> descriptorModels = model.descriptors();

      for(int i = 0; i < descs.length; i++) {
         PropertyDescriptor desc = descs[i];
         PresenterDescriptorModel descModel = descriptorModels.get(i);
         desc.setName(descModel.name());
         desc.setDisplayName(descModel.displayName());
         Object value = null;

         if(descModel instanceof LineDescriptorModel) {
            value = Util.getStyleConstantsFromString(
               ((LineDescriptorModel) descModel).value());
         }
         else if(descModel instanceof BooleanDescriptorModel) {
            value = ((BooleanDescriptorModel) descModel).value();
         }
         else if(descModel instanceof IntDescriptorModel) {
            value = ((IntDescriptorModel) descModel).value();
         }
         else if(descModel instanceof DoubleDescriptorModel) {
            value = ((DoubleDescriptorModel) descModel).value();
         }
         else if(descModel instanceof FontDescriptorModel) {
            value = ((FontDescriptorModel) descModel).value().toFont();
         }
         else if(descModel instanceof ColorDescriptorModel) {
            String color = ((ColorDescriptorModel) descModel).value();
            value = color == null || color.isEmpty() ? null : Color.decode(color);
         }
         else if(descModel instanceof SizeDescriptorModel) {
            SizeDescriptorModel size = (SizeDescriptorModel) descModel;
            value = new Dimension(size.width(), size.height());
         }
         else if(descModel instanceof InsetsDescriptorModel) {
            InsetsDescriptorModel insets = (InsetsDescriptorModel) descModel;
            value = new Insets(insets.top(), insets.left(), insets.bottom(), insets.right());
         }
         else if(descModel instanceof ImageDescriptorModel) {
            ImageLocation location = new ImageLocation(null);
            location.setPath(((ImageDescriptorModel) descModel).value().selectedImage());

            if(location.getPath() != null) {
               location.setPathType(3);
               value = new MetaImage(location);
            }
         }
         else {
            value = ((StringDescriptorModel) descModel).value();
         }

         ref.setParameter(descModel.name(),
                          valueToSave(model.presenter(), descModel.name(), value,
                                      isModernTableCell(assembly)));
      }

      int hint = AbstractVSAssembly.VIEW_CHANGED;

      if(layout) {
         AddLayoutObjectCommand command = new AddLayoutObjectCommand();
         command.setObject(vsLayoutService.createObjectModel(rvs, layoutAssembly,
                                                             objectModelService));
         command.setRegion(layoutRegion);
         commandDispatcher.sendCommand(command);
      }
      else {
         coreLifecycleService.execute(rvs, assembly.getName(), linkUri, hint, commandDispatcher);
      }

      return null;
   }


   /**
    * The value to store for a presenter property the dialog returned. The dialog shows the
    * effective value, which for an Image presenter's Maintain Aspect Ratio on a modern table is
    * the default of keeping it. Ticked is that default, so it is not stored as the author's
    * choice (null removes it): a stored value would no longer follow the default, and would also
    * hold on a table that is turned back to classic.
    */
   static Object valueToSave(String presenter, String property, Object value, boolean modern) {
      if(modern && Boolean.TRUE.equals(value) && "maintainAspectRatio".equals(property) &&
         ImagePresenter.class.getName().equals(presenter))
      {
         return null;
      }

      return value;
   }

   /**
    * Whether the assembly carries the modern mark (a table or a text), for what the dialog shows
    * of it. The org switch is not read: an assembly's own mark decides, as for the table defaults.
    */
   static boolean isModernAssembly(VSAssembly assembly) {
      VizContext ctx = assembly == null ? null : VizContext.of(assembly.getVSAssemblyInfo());
      return ctx != null && ctx.modern;
   }

   /**
    * Whether the presenter being saved sits in a cell of a modern table. Only a table cell gets
    * the modern defaults, filled in by VSFormatTableLens. A text assembly, or a text in a print
    * layout, shows the raw value in the dialog and has no default to follow, even when it carries
    * a viz mark, so its ticked value has to be saved.
    */
   static boolean isModernTableCell(VSAssembly assembly) {
      if(!(assembly instanceof TableDataVSAssembly)) {
         return false;
      }

      VizContext ctx = VizContext.of(assembly.getVSAssemblyInfo());
      return ctx != null && ctx.modern;
   }

   private PresenterDescriptorModel getDescriptorModel(RuntimeViewsheet rvs,
                                                       PropertyDescriptor desc,
                                                       Presenter presenter,
                                                       Object paramValue)
      throws Exception
   {
      String name = desc.getName();
      String displayName = BeanUtil.getBeanDisplayName(name);
      Object value = desc.getReadMethod().invoke(presenter, new Object[0]);
      PresenterDescriptorModel model;
      Class cls = desc.getPropertyType();

      if("border".equals(name)) {
         model = LineDescriptorModel.builder()
            .name(name)
            .displayName(displayName)
            .displayName(displayName)
            .editor("LinePropertyEditor")
            .value(Util.getLineStyleName((Integer) value))
            .build();
      }
      else if(cls == boolean.class || cls == Boolean.class) {
         model = BooleanDescriptorModel.builder()
            .name(name)
            .displayName(displayName)
            .value((Boolean) value)
            .editor("AsCheckboxPropertyEditor")
            .build();
      }
      else if(cls == int.class || cls == Integer.class) {
         model = IntDescriptorModel.builder()
            .name(name)
            .displayName(displayName)
            .value((Integer) value)
            .editor("IntPropertyEditor")
            .build();
      }
      else if(cls == long.class || cls == Long.class) {
         model = IntDescriptorModel.builder()
            .name(name)
            .displayName(displayName)
            .value((Integer) value)
            .editor("IntPropertyEditor")
            .build();
      }
      else if(cls == float.class || cls == Float.class) {
         model = DoubleDescriptorModel.builder()
            .name(name)
            .displayName(displayName)
            .value((Double) value)
            .editor("DoublePropertyEditor")
            .build();
      }
      else if(cls == double.class || cls == Double.class ||
         Number.class.isAssignableFrom(cls))
      {
         model = DoubleDescriptorModel.builder()
            .name(name)
            .displayName(displayName)
            .value((Double) value)
            .editor("DoublePropertyEditor")
            .build();
      }
      else if(Font.class.isAssignableFrom(cls)) {
         model = FontDescriptorModel.builder()
            .name(name)
            .displayName(displayName)
            .value(new FontInfo((Font) value))
            .editor("FontPropertyEditor")
            .build();
      }
      else if(Color.class.isAssignableFrom(cls)) {
         String color = value == null ? "" : "#" + Tool.colorToHTMLString(((Color) value));
         model = ColorDescriptorModel.builder()
            .name(name)
            .displayName(displayName)
            .value(color)
            .editor("ColorPropertyEditor")
            .build();
      }
      else if(Dimension.class.isAssignableFrom(cls)) {
         model = SizeDescriptorModel.builder()
            .name(name)
            .displayName(displayName)
            .width(((Dimension) value).width)
            .height(((Dimension) value).height)
            .editor("SizePropertyEditor")
            .build();
      }
      else if(Insets.class.isAssignableFrom(cls)) {
         model = InsetsDescriptorModel.builder()
            .name(name)
            .displayName(displayName)
            .top(((Insets) value).top)
            .bottom(((Insets) value).bottom)
            .left(((Insets) value).left)
            .right(((Insets) value).right)
            .editor("InsetsPropertyEditor")
            .build();
      }
      else if(cls == Image.class) {
         String path = null;

         if(value instanceof MetaImage) {
            path = ((MetaImage) value).getImageLocation().getPath();
         }
         else if(paramValue instanceof MetaImage) {
            path = ((MetaImage) paramValue).getImageLocation().getPath();
         }

         ImagePreviewPaneModel imageModel = ImagePreviewPaneModel.builder()
            .alpha(100)
            .animateGifImage(false)
            .allowNullImage(true)
            .selectedImage(path)
            .imageTree(imagePreviewPaneService.getImageTree(rvs))
            .build();

         model = ImageDescriptorModel.builder()
            .name(name)
            .displayName(displayName)
            .value(imageModel)
            .editor("ImagePropertyEditor")
            .build();
      }
      else {
         model = StringDescriptorModel.builder()
            .name(name)
            .displayName(displayName)
            .value((String) value)
            .editor("AsTextPropertyEditor")
            .build();
      }

      return model;
   }

   private TableDataPath getTableDataPath(int row, int col, RuntimeViewsheet rvs,
                                          VSAssembly assembly, VSTableLens lens)
   {
      TableDataPath path = null;

      if(rvs.isBinding() && assembly.getVSAssemblyInfo() instanceof CalcTableVSAssemblyInfo) {
         CalcTableVSAssemblyInfo calcInfo =
            (CalcTableVSAssemblyInfo) assembly.getVSAssemblyInfo();
         path = calcInfo.getCellDataPath(row, col);
      }

      if(path == null) {
         path = lens.getTableDataPath(row, col);
      }

      return path;
   }

   private static final Logger LOG =
      LoggerFactory.getLogger(PresenterPropertyDialogService.class);

   private final ViewsheetService viewsheetService;
   private final CoreLifecycleService coreLifecycleService;
   private final VSObjectModelFactoryService objectModelService;
   private final VSLayoutService vsLayoutService;
   private final ImagePreviewPaneService imagePreviewPaneService;
}
