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
import inetsoft.util.Tool;

import java.io.IOException;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;

/**
 * Field-level serializer for the values of the list input assemblies (combo box, radio button,
 * check box). A timestamp whose milliseconds are not zero is written with the milliseconds so
 * that items that differ only by the milliseconds stay distinguishable on the client (Bug
 * #83267). Every other value, including a timestamp with zero milliseconds, is written exactly
 * as the default serialization would write it.
 */
public class TimestampMillisSerializer extends StdSerializer<Object> {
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
      else {
         provider.defaultSerializeValue(value, gen);
      }
   }
}
