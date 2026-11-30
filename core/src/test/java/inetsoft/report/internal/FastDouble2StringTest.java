/*
 * inetsoft-core - StyleBI is a business intelligence web application.
 * Copyright © 2024, InetSoft Technology Corp, All Rights Reserved.
 *
 * The software and information contained herein are copyrighted and
 * proprietary to InetSoft Technology Corp. This software is furnished
 * pursuant to a written license agreement and may be used, copied,
 * transmitted, and stored only in accordance with the terms of such
 * license and with the inclusion of the above copyright notice. Please
 * refer to the file "COPYRIGHT" for further copyright and licensing
 * information. This software and information or any other copies
 * thereof may not be provided or otherwise made available to any other
 * person.
 */
package inetsoft.report.internal;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@Tag("core")
class FastDouble2StringTest {
   @Test
   void valuesAboveTheIntRangeKeepTheirOwnText() {
      FastDouble2String f = new FastDouble2String(10);
      assertEquals("2147483648", f.double2String(2147483648.0));
      assertEquals("5000000001", f.double2String(5000000001.0));
      assertEquals("-5000000001", f.double2String(-5000000001.0));
      assertEquals("9007199254740982", f.double2String(9007199254740982.0));
      assertEquals("5000000001.5", f.double2String(5000000001.5));
      assertNotEquals(f.double2String(5000000001.0), f.double2String(5000000005.0));
   }

   @Test
   void valuesInsideTheIntRangeAreUnchanged() {
      FastDouble2String f = new FastDouble2String(10);
      assertEquals("0", f.double2String(0.0));
      assertEquals("2147483647", f.double2String(2147483647.0));
      assertEquals("-12", f.double2String(-12.0));
      assertEquals("12.5", f.double2String(12.5));
   }
}
