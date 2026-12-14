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
package inetsoft.web.binding.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import inetsoft.report.internal.binding.*;
import inetsoft.uql.Condition;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.JunctionOperator;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.DateCondition;
import inetsoft.uql.asset.SNamedGroupInfo;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XNamedGroupInfo;
import inetsoft.util.Tool;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import inetsoft.web.composer.model.condition.ConditionExpression;
import inetsoft.web.composer.model.condition.ConditionModel;
import inetsoft.web.composer.model.condition.ConditionValueModel;
import inetsoft.web.composer.model.condition.JunctionOperatorModel;
import inetsoft.web.composer.model.condition.ConditionUtil;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class NamedGroupInfoModel implements Serializable {
   public NamedGroupInfoModel() {
   }

   public NamedGroupInfoModel(XNamedGroupInfo ong) {
      if(ong == null) {
         return;
      }

      if(ong instanceof AssetNamedGroupInfo) {
         AssetNamedGroupInfo ang =(AssetNamedGroupInfo)ong;
         setName(ang.getName());
      }
      else if(ong instanceof SNamedGroupInfo) {
         SNamedGroupInfo sng = (SNamedGroupInfo)ong;
         String[] names = sng.getGroups();

         for(String name : names) {
            List value = sng.getGroupValue(name);
            GroupCondition gcond = new GroupCondition(name, value);
            addGroup(gcond);
         }

         setName("Custom");
      }
      else if(ong instanceof ExpertNamedGroupInfo) {
         ExpertNamedGroupInfo eng = (ExpertNamedGroupInfo)ong;
         String[] names = eng.getGroups();

         for(String name : names) {
            ConditionList conds = eng.getGroupCondition(name);
            List<Object> vals = new ArrayList<>();

            for(int a = 0; a < conds.getSize(); a++) {
               Condition cond = conds.getCondition(a);

               if(cond == null) {
                  continue;
               }

               List values = cond.getValues();

               for(int i = 0; i < values.size(); i++) {
                  if(!vals.contains(values.get(i))) {
                     vals.add(values.get(i));
                  }
               }
            }

            GroupCondition gcond = new GroupCondition(name, vals);
            addGroup(gcond);
         }
         setName("Custom");
      }

      setType(ong.getType());
   }

   public void fixNamedGroupInfoModel(XNamedGroupInfo namedGroupInfo,
                                       DataRefModelFactoryService refModelService)
   {
      if(namedGroupInfo == null) {
         return;
      }

      int type = namedGroupInfo.getType();

      if(type != XNamedGroupInfo.EXPERT_NAMEDGROUP_INFO &&
         type != XNamedGroupInfo.SIMPLE_NAMEDGROUP_INFO)
      {
         return;
      }

      String[] groups = namedGroupInfo.getGroups();

      if(groups == null || groups.length == 0) {
         return;
      }

      for(String group : groups) {
         Object[] cons = ConditionUtil
            .fromConditionListToModel(namedGroupInfo.getGroupCondition(group), refModelService);
         ConditionExpression conExp = new ConditionExpression();
         conExp.setName(group);
         conExp.setList(cons);
         addCondition(conExp);
      }

      setType(XNamedGroupInfo.EXPERT_NAMEDGROUP_INFO);
   }

   /**
    * Create XNamedGroupInfo by the target namedgroup model.
    * @param fld       the base field of the namedgroup.
    * @return
    * @throws Exception
    */
   public XNamedGroupInfo createNamedGroupInfo(DataRef fld) throws Exception {
      int type = getType();

      if(type == XNamedGroupInfo.ASSET_NAMEDGROUP_INFO_REF) {
         AssetRepository rep = AssetUtil.getAssetRepository(false);

         if(rep == null) {
            return null;
         }

         AssetNamedGroupInfo[] infos = SummaryAttr.getAssetNamedGroupInfos(fld, rep, null);

         if(infos == null || infos.length == 0) {
            return null;
         }

         for(int j = 0; infos != null && j < infos.length; j++) {
            AssetNamedGroupInfo info = infos[j];

            if(Tool.equals(getName(), info.getName())) {
               return info;
            }
         }
      }
      else if(type == XNamedGroupInfo.SIMPLE_NAMEDGROUP_INFO) {
         SimpleNamedGroupInfo sinfo = new SimpleNamedGroupInfo();
         List<GroupCondition> groups = getGroups();

         if(groups != null && groups.size() > 0) {
            for(GroupCondition group : groups) {
               sinfo.setGroupValue(group.getName(), group.getValue());
            }
         }

         return sinfo;
      }
      else if(type == XNamedGroupInfo.EXPERT_NAMEDGROUP_INFO && getConditions() != null) {
         ExpertNamedGroupInfo expertInfo = new ExpertNamedGroupInfo();
         List<ConditionExpression> conds = getConditions();

         if(conds != null && !conds.isEmpty()) {
            for(ConditionExpression item : conds) {
               String group = item.getName();

               if(item.getList() == null) {
                  continue;
               }

               ConditionList conditionList = ConditionUtil.fromModelToConditionList(
                  item.getList(), null, null, null);
               normalizeDateInGroupCondition(conditionList);
               expertInfo.setGroupCondition(group, conditionList);
            }
         }
         else if(getGroups() != null) {
            getGroups().forEach(group -> {
               List values = group.getValue();

               if(values == null) {
                  return;
               }

               for(Object value : values) {
                  expertInfo.setGroupCondition(group.getName(),
                     ExpertNamedGroupInfo.createManualCondition(fld, Tool.getDataString(value)));
               }
            });
         }

         return expertInfo;
      }

      return null;
   }

   /**
    * A date_in-resolved named-group condition comes back from
    * ConditionUtil.fromModelToConditionList() as a single ConditionItem wrapping a
    * DateCondition clone (see ConditionUtil.java's DATE_IN branch). NamedRangeRef's
    * getExpression()/getScriptExpression() only know how to render a plain
    * GREATER_THAN(>=)/AND/LESS_THAN(<=) range - a DateCondition isn't even a Condition
    * (they're sibling subclasses of AbstractCondition), so it falls through their
    * deprecated ConditionItem.getCondition() accessor as a blank, always-empty condition.
    * Expand the DateCondition into that range shape here, at the point the named group's
    * condition is constructed, so NamedRangeRef needs no changes.
    */
   static void normalizeDateInGroupCondition(ConditionList conditionList) {
      if(conditionList == null || conditionList.getConditionSize() != 1) {
         return;
      }

      ConditionItem item = conditionList.getConditionItem(0);

      if(item == null || !(item.getXCondition() instanceof DateCondition)) {
         return;
      }

      DateCondition dateCondition = (DateCondition) item.getXCondition();

      if(dateCondition.isNegated()) {
         // Negation can't be expressed by the GREATER_THAN/LESS_THAN range shape below
         // (that would require a NOT/OR-of-two-ranges shape NamedRangeRef doesn't support) -
         // leave the list alone rather than silently producing the wrong-signed range.
         return;
      }

      DataRef attribute = item.getAttribute();
      // isTimestamp must reflect the bound field's actual data type, not the
      // DateCondition's own type (every DateCondition ctor hardcodes type = XSchema.DATE),
      // matching the existing precedent in XUtil.convertDateCondition().
      boolean isTimestamp = attribute != null && XSchema.TIME_INSTANT.equals(attribute.getDataType());
      Condition range = dateCondition.toSqlCondition(isTimestamp);

      if(range == null || range.getValueCount() != 2) {
         return;
      }

      Condition start = new Condition(dateCondition.getType());
      start.setOperation(XCondition.GREATER_THAN);
      start.setEqual(true);
      start.addValue(range.getValue(0));

      Condition end = new Condition(dateCondition.getType());
      end.setOperation(XCondition.LESS_THAN);
      end.setEqual(true);
      end.addValue(range.getValue(1));

      int level = item.getLevel();

      conditionList.removeAllItems();
      conditionList.append(new ConditionItem(attribute, start, level));
      conditionList.append(new JunctionOperator(JunctionOperator.AND, level));
      conditionList.append(new ConditionItem(attribute, end, level));
   }

   /**
    * The {group name -> member values} of an EXPERT group whose every group is a plain
    * membership list -- positive EQUAL_TO / NULL ("" member) / ONE_OF conditions on the given
    * column, OR-joined at level 0 -- or null when the group is anything else (or in any doubt).
    * Values come from the conditions, as the flat {@code groups} list drops the "" member.
    * This is the shape a chart's value group takes once a chart write has promoted it to an
    * EXPERT group, so the external-service read side and the Composer group operations both recognize it
    * through here.
    *
    * @param column the dimension's own column name the conditions must be on.
    */
   public Map<String, List<Object>> plainMembership(String column) {
      if(getType() != XNamedGroupInfo.EXPERT_NAMEDGROUP_INFO || getConditions() == null ||
         getConditions().isEmpty() || column == null)
      {
         return null;
      }

      Map<String, List<Object>> result = new LinkedHashMap<>();

      for(ConditionExpression ce : getConditions()) {
         Object[] list = ce == null ? null : ce.getList();

         if(ce == null || ce.getName() == null || list == null || list.length == 0 ||
            list.length % 2 == 0)
         {
            return null;
         }

         List<Object> values = new ArrayList<>();
         boolean nullMember = false;

         for(int i = 0; i < list.length; i++) {
            if(i % 2 == 1) {
               if(!(list[i] instanceof JunctionOperatorModel junction) ||
                  junction.getType() != JunctionOperator.OR || junction.getLevel() != 0)
               {
                  return null;
               }

               continue;
            }

            if(!(list[i] instanceof ConditionModel cond) || cond.isNegated() ||
               cond.getLevel() != 0 || cond.getField() == null ||
               !column.equals(cond.getField().getName()))
            {
               return null;
            }

            ConditionValueModel[] cvs = cond.getValues();

            if(cond.getOperation() == XCondition.NULL) {
               if(cvs != null && cvs.length > 0) {
                  return null;
               }

               values.add("");
               nullMember = true;
            }
            else if(cond.getOperation() == XCondition.EQUAL_TO ||
                    cond.getOperation() == XCondition.ONE_OF)
            {
               if(cvs == null || cvs.length == 0 ||
                  cond.getOperation() == XCondition.EQUAL_TO && cvs.length != 1)
               {
                  return null;
               }

               // SNamedGroupInfo writes an empty member as IS NULL OR = '', so the = '' half
               // is the same "" member the IS NULL condition already added
               if(nullMember && cond.getOperation() == XCondition.EQUAL_TO &&
                  cvs[0] != null && ConditionValueModel.VALUE.equals(cvs[0].getType()) &&
                  "".equals(plainValue(cvs[0].getValue())))
               {
                  continue;
               }

               for(ConditionValueModel cv : cvs) {
                  if(cv == null || !ConditionValueModel.VALUE.equals(cv.getType())) {
                     return null;
                  }

                  values.add(plainValue(cv.getValue()));
               }
            }
            else {
               return null;
            }
         }

         result.put(ce.getName(), values);
      }

      return result;
   }

   /** Strips the JDBC date/time escape ({d '..'}, {t '..'}, {ts '..'}) a date member reads as. */
   private static Object plainValue(Object value) {
      if(value instanceof String str) {
         Matcher matcher = JDBC_ESCAPE.matcher(str.trim());

         if(matcher.matches()) {
            return matcher.group(1);
         }
      }

      return value;
   }

   private static final Pattern JDBC_ESCAPE =
      Pattern.compile("\\{(?:d|t|ts)\\s+'([^']*)'\\}");

   public void addOriginalExpertCondition(ConditionExpression conditionExpression) {
      if(conditionExpression == null || conditionExpression.getName() == null) {
         return;
      }

      if(originalExpertCondition == null) {
         originalExpertCondition = new ArrayList<>();
      }

      int index = -1;

      for(int i = 0; i < originalExpertCondition.size(); i++) {
         ConditionExpression item  = originalExpertCondition.get(i);

         if(item == null) {
            continue;
         }

         if(conditionExpression.getName().equals(item.getName())) {
            index = i;
            break;
         }
      }

      if(index == -1) {
         originalExpertCondition.add(conditionExpression);
      }
      else {
         originalExpertCondition.remove(index);
         originalExpertCondition.add(conditionExpression);
      }
   }

   public List<ConditionExpression> getOriginalExpertCondition() {
      return originalExpertCondition;
   }

   public void setOriginalExpertCondition(List<ConditionExpression> originalExpertCondition) {
      this.originalExpertCondition = originalExpertCondition;
   }

   public int getType() {
      return type;
   }

   public void setType(int type) {
      this.type = type;
   }

   public String getName() {
      return name;
   }

   public void setName(String name) {
      this.name = name;
   }

   public List<GroupCondition> getGroups() {
      return groups;
   }

   public void addGroup(GroupCondition group) {
      groups.add(group);
   }

   @JsonIgnore
   public XNamedGroupInfo getXNamedGroupInfo() {
      return xNamedGroupInfo;
   }

   @JsonIgnore
   public void setXNamedGroupInfo(XNamedGroupInfo xNamedGroupInfo) {
      this.xNamedGroupInfo = xNamedGroupInfo;
   }

   public void setConditions(List<ConditionExpression> conds) {
      this.conds = conds;
   }

   public List<ConditionExpression> getConditions() {
      return conds;
   }

   public void addCondition(ConditionExpression cond) {
      conds.add(cond);
   }

   private int type = 0;
   private String name;
   private List<GroupCondition> groups = new ArrayList<>();
   private List<ConditionExpression> conds = new ArrayList<>();
   private List<ConditionExpression> originalExpertCondition = new ArrayList<>();
   @JsonIgnore
   private XNamedGroupInfo xNamedGroupInfo;
}
