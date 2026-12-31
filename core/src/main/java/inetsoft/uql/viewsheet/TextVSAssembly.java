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
package inetsoft.uql.viewsheet;

import inetsoft.uql.asset.*;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardLayouts;

import java.util.*;

/**
 * TextVSAssembly represents one text assembly contained in a
 * <tt>Viewsheet</tt>.
 *
 * @version 8.5
 * @author InetSoft Technology Corp
 */
public class TextVSAssembly extends OutputVSAssembly {
   /**
    * Constructor.
    */
   public TextVSAssembly() {
      super();
   }

   /**
    * Constructor.
    */
   public TextVSAssembly(Viewsheet vs, String name) {
      super(vs, name);
   }

   /**
    * Create assembly info.
    * @return the associated assembly info.
    */
   @Override
   protected VSAssemblyInfo createInfo() {
      return new TextVSAssemblyInfo();
   }

   /**
    * Get the type.
    * @return the type of the assembly.
    */
   @Override
   public int getAssemblyType() {
      return Viewsheet.TEXT_ASSET;
   }

   /**
    * Get the text value.
    * @return the text value of the text assembly.
    */
   public String getTextValue() {
      return getTextInfo().getTextValue();
   }

   /**
    * Set the text value.
    * @param value the specified text value.
    */
   public void setTextValue(String value) {
      getTextInfo().setTextValue(value);
   }

   /**
    * Get the text.
    * @return the text of the text assembly.
    */
   public String getText() {
      return getTextInfo().getText();
   }

   /**
    * Get the value.
    * @return the value.
    */
   @Override
   public Object getValue() {
      return getTextInfo().getValue();
   }

   /**
    * Set the value.
    * @param val the specified value.
    */
   @Override
   public void setValue(Object val) {
      getTextInfo().setValue(val);
   }

   /**
    * Get text assembly info.
    * @return the text assembly info.
    */
   protected TextVSAssemblyInfo getTextInfo() {
      return (TextVSAssemblyInfo) getInfo();
   }

   /**
    * Get the worksheet assemblies depended on.
    * @return the worksheet assemblies depended on.
    */
   @Override
   public AssemblyRef[] getDependedWSAssemblies() {
      AssemblyRef[] refs = super.getDependedWSAssemblies();
      KpiCard card = getTextInfo().getKpiCard();

      if(card != null) {
         return getCardWSAssemblies(refs, card);
      }

      if(refs.length == 0) {
         List<DynamicValue> dvalues = getViewDynamicValues(true);
         Set<AssemblyRef> set = new HashSet<>();
         VSUtil.getDynamicValueDependeds(dvalues, set, getViewsheet().getBaseWorksheet(), this);
         refs = set.toArray(new AssemblyRef[0]);
      }

      return refs;
   }

   // a card is bound and has expressions and a second table
   private AssemblyRef[] getCardWSAssemblies(AssemblyRef[] refs, KpiCard card) {
      Set<AssemblyRef> set = new LinkedHashSet<>(Arrays.asList(refs));
      Worksheet ws = getWorksheet();
      VSUtil.getDynamicValueDependeds(getViewDynamicValues(true), set, ws, this);

      if(ws != null && card.isTrendTableUsed() &&
         ws.getAssembly(card.getTrendTable()) instanceof TableAssembly table)
      {
         set.add(new AssemblyRef(AssemblyRef.INPUT_DATA, table.getAssemblyEntry()));
      }

      return set.toArray(new AssemblyRef[0]);
   }

   /**
    * Get the assemblies depended on by its data, for a card also those of its target and date.
    */
   @Override
   public void getDependeds(Set<AssemblyRef> set) {
      super.getDependeds(set);

      if(getTextInfo().isCard()) {
         Set<AssemblyRef> refs = new HashSet<>();
         VSUtil.getDynamicValueDependeds(
            getTextInfo().getKpiCard().getDataValues(), refs, getViewsheet(), this);

         for(AssemblyRef ref : refs) {
            // an expression reads what an input holds, as a variable does
            set.add(getViewsheet().getAssembly(ref.getEntry()) instanceof InputVSAssembly ?
               new AssemblyRef(AssemblyRef.OUTPUT_DATA, ref.getEntry()) : ref);
         }
      }
   }

   /**
    * Get the columns that the data is read from, for a card also those of its settings.
    */
   @Override
   public DataRef[] getBindingRefs() {
      DataRef[] refs = super.getBindingRefs();
      KpiCard card = getTextInfo().getKpiCard();

      if(card == null) {
         return refs;
      }

      List<DataRef> all = new ArrayList<>(Arrays.asList(refs));
      boolean row = card.getMode() == KpiCard.Mode.ROW;
      addColumns(all, getTableName(), row ?
         new String[] { card.getPreviousColumn(), card.getTargetColumn() } :
         new String[] { card.getDateField() });

      if(card.isTrendTableUsed()) {
         addColumns(all, card.getTrendTable(), card.getTrendDateField(), card.getTrendMeasure());
      }

      return all.toArray(new DataRef[0]);
   }

   private void addColumns(List<DataRef> refs, String table, String... names) {
      Worksheet ws = getWorksheet();

      if(ws == null || table == null || !(ws.getAssembly(table) instanceof TableAssembly assembly)) {
         return;
      }

      for(String name : names) {
         DataRef ref = name == null ? null : assembly.getColumnSelection(true).getAttribute(name);
         ref = ref != null || name == null ? ref : getViewsheet().getCalcField(table, name);

         if(ref != null && !refs.contains(ref)) {
            refs.add(ref);
         }
      }
   }

   @Override
   public void getViewDependeds(Set<AssemblyRef> set, boolean self) {
      super.getViewDependeds(set, self);
      getTextInfo().getRichTitleDependeds(set);
   }

   /**
    * Get the variables of the conditions and the highlights and, for a card, of its pieces'
    * rules. A card draws no highlight, but a scheduled alert still asks it for them.
    */
   @Override
   public UserVariable[] getAllVariables() {
      if(!getTextInfo().isCard()) {
         return super.getAllVariables();
      }

      List<UserVariable> list = new ArrayList<>(Arrays.asList(super.getAllVariables()));

      if(getTextInfo().getRichTitle() != null) {
         Viewsheet.mergeVariables(list, getTextInfo().getRichTitle().getAllVariables());
      }

      return list.toArray(new UserVariable[0]);
   }

   @Override
   public void renameBindingCol(String oname, String nname) {
      super.renameBindingCol(oname, nname);

      if(getTextInfo().isCard()) {
         KpiCard card = getTextInfo().getKpiCard();
         card.renameColumn(oname, nname);

         if(card.getTrendTable() != null &&
            card.getTrendTable().equals(getScalarBindingInfo().getTableName()))
         {
            card.renameTrendColumn(oname, nname);
         }
      }
   }

   @Override
   public void removeBindingCol(String ref) {
      super.removeBindingCol(ref);

      if(getTextInfo().isCard()) {
         KpiCard card = getTextInfo().getKpiCard();
         KpiCard before = card.clone();

         if(card.renameColumn(ref, null) && getTextInfo().getRichTitle() != null) {
            KpiCardLayouts.update(getTextInfo().getRichTitle(), before, card);
         }
      }
   }

   /**
    * Get a text that shows a KPI card as plain text, for a format that can't draw cards.
    * @return this text when it is not a card.
    */
   public TextVSAssembly toFlatText() {
      if(!getTextInfo().isCard()) {
         return this;
      }

      String text = getText();
      TextVSAssembly flat = (TextVSAssembly) clone();
      TextVSAssemblyInfo info = flat.getTextInfo();
      // an alert tests it against the text's highlights
      Object value = info.getValue();
      // while it is a card, so that no highlight is drawn; the stored ones stay for alerts
      info.updateHighlight(null, null);
      info.setKpiCard(null);
      info.setRichTitle(null);
      info.setAutoSizeValue(false);
      info.setShadowValue(false);
      info.setUrlValue(false);
      info.setUrl(false);
      VSFormat format = info.getFormat().getUserDefinedFormat();
      format.setPresenterValue(null, false);
      format.setPresenter(null, false);
      // no design text, or a sentence equal to it would give way to the value
      info.setTextValue(null);
      info.setText(text == null ? "" : text);
      info.setDisplayText(text);
      info.setValue(value);
      return flat;
   }

   /**
    * check show details of the table.
    */
   public boolean isShowDetail() {
      return showDetail;
   }

   /**
    * Set show details of the table.
    */
   public void setShowDetail(boolean showDetail) {
      this.showDetail = showDetail;
   }

   private boolean showDetail;
}
