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
package inetsoft.web.binding.service.graph;

import inetsoft.uql.erm.DataRef;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.TealColorFrameWrapper;
import inetsoft.uql.viewsheet.graph.aesthetic.VisualFrameWrapper;
import inetsoft.web.binding.model.graph.*;
import inetsoft.web.binding.model.graph.aesthetic.VarianceColorModel;
import inetsoft.web.binding.model.graph.aesthetic.VisualFrameModel;
import inetsoft.web.binding.service.graph.aesthetic.VisualFrameModelFactoryService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class AestheticRefModelFactory {
   @Autowired
   public AestheticRefModelFactory(VisualFrameModelFactoryService vFactoryService,
                                   ChartRefModelFactoryService cFactoryService)
   {
      this.vFactoryService = vFactoryService;
      this.cFactoryService = cFactoryService;
   }

   public AestheticInfo createAestheticInfo(AestheticRef aref, ChartInfo cinfo,
                                            OriginalDescriptor original)
   {
      if(aref == null || cinfo == null) {
         return null;
      }

      VisualFrameWrapper wrapper = aref.getVisualFrameWrapper();
      VisualFrameModel frameModel = drawnDiverging(aref, cinfo) ? new VarianceColorModel() :
         wrapper == null ? null : vFactoryService.createVisualFrameModel(wrapper);

      // textfield is edited by set and gettextformat request,
      // don't need to send model for textframe.
      if(frameModel != null) {
         frameModel.setField(aref.getFullName());
      }

      DataRef dataRef = aref.getDataRef();
      ChartRefModel dataModel = null;

      if(dataRef instanceof ChartRef) {
         dataModel = cFactoryService.createRefModel(
            (ChartRef) dataRef, cinfo, original);
      }

      AestheticInfo model = new AestheticInfo();
      model.setDataInfo(dataModel);
      model.setFrame(frameModel);

      return model;
   }

   public AestheticRef pasteAestheticRef(ChartInfo cinfo, AestheticRef ref, AestheticInfo model) {
      if(model == null) {
         return null;
      }

      if(ref == null) {
         ref = createAestheticRef(cinfo);
      }

      if(model.getDataInfo() != null) {
         DataRef dataRef = cFactoryService.pasteChartRef(cinfo, model.getDataInfo());
         ref.setDataRef(dataRef);
      }

      VisualFrameWrapper wrapper = ref.getVisualFrameWrapper();
      VisualFrameWrapper nwrapper =
         vFactoryService.updateVisualFrameWrapper(wrapper, model.getFrame());

      // A null result means the model carried no frame. What that means depends on what was
      // already there, and the two cases are not the same request:
      //
      //   - the ref already had a wrapper: this is the clear it always was. Writing null keeps
      //     the behaviour every caller of this method has had, including the model builder's
      //     text-field path, where createAestheticInfo deliberately sends no frame model.
      //   - the ref is brand new (first bind): there is nothing to clear, and the frame will be
      //     supplied by GraphUtil.fixVisualFrame. Writing null here would be a no-op with a
      //     different name.
      //
      // The first-bind case with a frame present is the one this method used to get wrong: it
      // called model.getFrame().createVisualFrame() directly, which builds a bare default of the
      // right class and copies none of the model's values. It now takes the same
      // updateVisualFrameWrapper path as a rebind, which does copy them.
      if(nwrapper != null || wrapper != null) {
         ref.setVisualFrameWrapper(nwrapper);
      }

      return ref;
   }

   // seeded Teal that draws diverging is shown as the Variance ramp it looks like
   private boolean drawnDiverging(AestheticRef aref, ChartInfo cinfo) {
      return cinfo instanceof VSChartInfo &&
         aref.getVisualFrameWrapper() instanceof TealColorFrameWrapper teal &&
         !teal.isAuthorRamp() &&
         ((VSChartInfo) cinfo).getDivergingColorFields().contains(aref.getFullName());
   }

   private AestheticRef createAestheticRef(ChartInfo cinfo) {
      return new VSAestheticRef();
   }

   private final VisualFrameModelFactoryService vFactoryService;
   private final ChartRefModelFactoryService cFactoryService;
}
