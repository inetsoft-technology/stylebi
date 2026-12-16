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
package inetsoft.web.composer.ws;

import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.asset.AggregateInfo;
import inetsoft.uql.asset.AggregateRef;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.ConcatenatedTableAssembly;
import inetsoft.uql.asset.GroupRef;
import inetsoft.uql.asset.TableAssembly;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.Tool;

import java.util.Arrays;

/**
 * Resolves a worksheet join key to the column a table outputs, with the type its rows actually
 * carry.
 */
public final class JoinKeyResolver {
   private JoinKeyResolver() {
   }

   /**
    * Resolves a field name against the table's column selection only (no AggregateInfo/HAVING
    * lookup -- callers that need that should go through {@code resolveField}), returning
    * {@code null} on a true miss instead of {@code resolveField}'s {@code AttributeRef}
    * not-found placeholder. Column mutators (remove/rename/visibility) need a real miss to stay
    * distinguishable from a match, which the placeholder does not allow.
    */
   public static DataRef resolveFieldOrNull(TableAssembly t, String field, boolean post) {
      ColumnSelection cs = t.getColumnSelection(post);

      if(cs != null && field != null) {
         // Try direct lookup first (handles both raw name and alias via ColumnSelection).
         DataRef col = cs.getAttribute(field);

         if(col != null) {
            return col;
         }

         // Fallback: scan for alias match (getAttribute may not check aliases on all paths).
         for(int i = 0; i < cs.getAttributeCount(); i++) {
            DataRef ref = cs.getAttribute(i);

            if(ref instanceof ColumnRef cr &&
               field.equals(cr.getAlias()))
            {
               return cr;
            }
         }
      }

      return null;
   }

   /**
    * Bug #78258 (WBS-109): resolves a join key to the column the table actually OUTPUTS. On an
    * aggregated table that is the public (post-aggregation) selection -- an aggregate alias there
    * carries the aggregate's own type, while the private selection still holds the source column
    * (so {@code Count(COMPANY_NAME) AS N_CUST} would read as the string source column). A key
    * that is not an output column falls back to the private selection, so nothing newly fails to
    * resolve.
    *
    * @return the resolved column, or {@code null} when the key resolves nowhere
    */
   public static DataRef resolveJoinKey(TableAssembly t, String key) {
      if(t == null || key == null) {
         return null;
      }

      boolean pub = t.isAggregate();
      DataRef ref = resolveFieldOrNull(t, key, pub);

      // The selection lookup is fuzzy (it also matches a column's source attribute), so on an
      // aggregated table require the key to be the output column's own name or alias; anything
      // else keeps resolving against the source column exactly as it did before.
      if(t.isAggregate() && !(ref instanceof ColumnRef cr &&
                              (key.equals(cr.getName()) || key.equals(cr.getAlias()))))
      {
         ref = resolveFieldOrNull(t, key, false);
         pub = false;
      }

      // A concatenation's stored type is narrowed to its first subtable's; join against the type
      // its rows actually carry. The stored selection is left alone (see mergedConcatSelection).
      if(ref instanceof ColumnRef cr) {
         String type = columnType(t, cr, pub);

         if(!Tool.equals(type, cr.getDataType())) {
            cr = (ColumnRef) cr.clone();
            cr.setDataType(type);
            ref = cr;
         }
      }

      return ref;
   }

   /**
    * Bug #78961: like {@code mergedConcatSelection} but also for an aggregated concatenation,
    * whose pre-aggregation columns carry the same merged subtable types.
    *
    * @return the merged selection, or {@code null} when {@code t} is not a concatenation or its
    *         subtables cannot be resolved
    */
   public static ColumnSelection mergedSubtableSelection(TableAssembly t) {
      if(!(t instanceof ConcatenatedTableAssembly concat)) {
         return null;
      }

      try {
         TableAssembly[] subs = concat.getTableAssemblies(true);

         if(subs == null || subs.length == 0 || Arrays.asList(subs).contains(null)) {
            return null;
         }

         ColumnSelection merged = ConcatenatedTableAssembly.getDefaultColumnSelection(subs);

         if(merged == null) {
            return null;
         }

         for(TableAssembly sub : subs) {
            if(!(sub instanceof ConcatenatedTableAssembly)) {
               continue;
            }

            ColumnSelection pub = sub.getColumnSelection(true);

            for(int i = 0; i < merged.getAttributeCount() && i < pub.getAttributeCount(); i++) {
               ColumnRef col = (ColumnRef) merged.getAttribute(i);
               col.setDataType(XSchema.mergeNumericType(
                  col.getDataType(), columnType(sub, pub.getAttribute(i), true)));
            }
         }

         return merged;
      }
      catch(RuntimeException e) {
         // a dangling or half-built subtable: keep reporting the stored types
         return null;
      }
   }

   /**
    * Bug #78961: the type {@code ref} (a column of {@code t}) carries in the rows, for a
    * concatenation. Conditions, joins and the model must agree with the data (and with a mirror
    * of the concatenation), not with the first subtable's type the stored selection keeps. For an
    * aggregated concatenation only a pre-aggregation column ({@code pub} false) or a group output
    * the grouping does not retype ({@code pub} true) takes the merged type; an aggregate output
    * keeps its own, even when it is named like a source column.
    *
    * @param pub whether {@code ref} comes from the public (output) selection
    */
   public static String columnType(TableAssembly t, DataRef ref, boolean pub) {
      if(!(t instanceof ConcatenatedTableAssembly)) {
         return ref.getDataType();
      }

      return columnType(t, ref, pub, mergedSubtableSelection(t));
   }

   /** {@link #columnType(TableAssembly, DataRef, boolean)} with a precomputed merged selection. */
   public static String columnType(TableAssembly t, DataRef ref, boolean pub,
                                   ColumnSelection merged)
   {
      String stored = ref.getDataType();

      if(merged == null || !(t instanceof ConcatenatedTableAssembly)) {
         return stored;
      }

      // a post-aggregate condition resolves to the AggregateInfo's GroupRef, not the column
      if(ref instanceof GroupRef grp && grp.getDataRef() instanceof ColumnRef gcol) {
         return t.isAggregate() && Tool.equals(grp.getDataType(), gcol.getDataType())
            ? effectiveType(merged, gcol) : stored;
      }

      // a post-aggregate condition on an unaliased aggregate resolves to the AggregateRef itself
      if(ref instanceof AggregateRef aref) {
         return t.isAggregate() && !isCrosstab(t) ? followInputType(aref, merged, stored) : stored;
      }

      if(!(ref instanceof ColumnRef cr)) {
         return stored;
      }

      if(!t.isAggregate() || !pub) {
         return effectiveType(merged, cr);
      }

      AggregateInfo ainfo = t.getAggregateInfo();
      GroupRef gref = ainfo == null || ainfo.isCrosstab() ? null : ainfo.getGroup(cr);

      if(gref == null) {
         return ainfo == null || ainfo.isCrosstab()
            ? stored : aggregateOutputType(ainfo, cr, merged, stored);
      }

      ColumnSelection priv = t.getColumnSelection(false);
      int idx = priv.indexOfAttribute(cr);

      // a named group / date level retypes the output; only a pass-through key is widened
      if(idx < 0 || !Tool.equals(gref.getDataType(), priv.getAttribute(idx).getDataType())) {
         return stored;
      }

      return effectiveType(merged, cr);
   }

   /**
    * Bug #79176 (item 2): the type of an aggregate output over a concatenation. A formula with a
    * fixed type (Sum, Count, ...) keeps the stored type. A formula that follows its input (Max,
    * Min, First, Last, Mode, the Nth and Pth family) takes the merged type of its source column,
    * as {@link AggregateRef#getDataType()} takes the source column's type, because the stored
    * source type is the first subtable's. A fixed-type formula keeps the stored type, which is
    * where {@code AggregateRef} already turns a percentage over an integer into a double.
    */
   private static String aggregateOutputType(AggregateInfo ainfo, ColumnRef out,
                                             ColumnSelection merged, String stored)
   {
      AggregateRef aref = ainfo.getAggregate(out);
      return aref == null ? stored : followInputType(aref, merged, stored);
   }

   private static boolean isCrosstab(TableAssembly t) {
      AggregateInfo ainfo = t.getAggregateInfo();
      return ainfo != null && ainfo.isCrosstab();
   }

   /** The merged type of {@code aref}'s source column when its formula follows its input. */
   private static String followInputType(AggregateRef aref, ColumnSelection merged, String stored) {
      AggregateFormula formula = aref.getFormula();

      if(formula == null || AggregateFormula.NONE.equals(formula) ||
         formula.getDataType() != null || !(aref.getDataRef() instanceof ColumnRef src))
      {
         return stored;
      }

      return effectiveType(merged, src);
   }

   /**
    * The type of {@code ref} per {@code merged} (see {@code mergedConcatSelection}), matched by
    * attribute like the refresh does; the stored type for an expression column, a column the
    * merged selection has no counterpart for, or a {@code null} {@code merged}.
    */
   public static String effectiveType(ColumnSelection merged, DataRef ref) {
      String stored = ref.getDataType();

      if(merged == null || !(ref instanceof ColumnRef col) || col.isExpression()) {
         return stored;
      }

      int idx = merged.indexOfAttribute(col);
      String type = idx < 0 ? null : merged.getAttribute(idx).getDataType();
      return type != null ? type : stored;
   }
}
