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
package inetsoft.web.json;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;
import inetsoft.uql.viewsheet.internal.SelectionSet;
import inetsoft.util.Tool;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;

/**
 * Field-level serializer for the values of the list input assemblies (combo box, radio button,
 * check box). A timestamp whose milliseconds are not zero is written with the milliseconds so
 * that items that differ only by the milliseconds stay distinguishable on the client (Bug
 * #83267). An integral number that a JavaScript double cannot hold exactly (a Long, BigInteger
 * or whole BigDecimal whose magnitude is at least 2^53) is written as a string so that the
 * client does not round it (Bug #83268), and so is a BigDecimal fraction with 16 or more
 * integer digits that a double does not hold (Bug #85402). Every other value, including a timestamp with zero
 * milliseconds and a number in the safe range, is written exactly as the default serialization
 * would write it.
 */
public class TimestampMillisSerializer extends StdSerializer<Object> {
   // 2^53, the first integer a double cannot distinguish from its successor
   private static final BigInteger UNSAFE_LIMIT = BigInteger.ONE.shiftLeft(53);

   public TimestampMillisSerializer() {
      super(Object.class);
   }

   @Override
   public void serialize(Object value, JsonGenerator gen, SerializerProvider provider)
      throws IOException
   {
      if(value instanceof Timestamp && ((Timestamp) value).getTime() % 1000 != 0) {
         // SimpleDateFormat is not thread safe, and this is only reached for ms != 0
         SimpleDateFormat fmt = Tool.createGregorianDateFormat("yyyy-MM-dd HH:mm:ss.SSS");
         gen.writeString(fmt.format((Timestamp) value));
      }
      else if(isUnsafeIntegral(value)) {
         gen.writeString(toBigInteger(value).toString());
      }
      else if(value instanceof BigDecimal && SelectionSet.isExactLargeIntegral(value)) {
         gen.writeString(((BigDecimal) value).toPlainString());
      }
      else {
         provider.defaultSerializeValue(value, gen);
      }
   }

   private static boolean isUnsafeIntegral(Object value) {
      BigInteger big = toBigInteger(value);
      return big != null && big.abs().compareTo(UNSAFE_LIMIT) >= 0;
   }

   /**
    * Gets the integral value of a Long, BigInteger or whole BigDecimal.
    *
    * @return the value, or null for any other value.
    */
   private static BigInteger toBigInteger(Object value) {
      if(value instanceof Long) {
         return BigInteger.valueOf((Long) value);
      }
      else if(value instanceof BigInteger) {
         return (BigInteger) value;
      }
      else if(value instanceof BigDecimal) {
         BigDecimal dec = (BigDecimal) value;

         try {
            return dec.toBigIntegerExact();
         }
         catch(ArithmeticException ex) {
            return null;
         }
      }

      return null;
   }
}
