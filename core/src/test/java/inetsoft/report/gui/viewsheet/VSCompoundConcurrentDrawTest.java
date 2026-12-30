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
package inetsoft.report.gui.viewsheet;

import inetsoft.report.TableDataPath;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Radio buttons and check boxes are the same picture when several exports draw them at once.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSCompoundConcurrentDrawTest {
   @Test
   void controlsDrawnAtOnceAreAsDrawnAlone() throws Exception {
      int[] alone = new int[CONTROLS];

      for(int i = 0; i < CONTROLS; i++) {
         alone[i] = draw(i);
      }

      assertEquals(CONTROLS, Arrays.stream(alone).distinct().count(), "premise");
      ExecutorService pool = Executors.newFixedThreadPool(THREADS);
      CyclicBarrier start = new CyclicBarrier(THREADS);
      List<Future<Integer>> results = new ArrayList<>();

      try {
         for(int t = 0; t < THREADS; t++) {
            int offset = t;
            results.add(pool.submit(() -> {
               int different = 0;
               start.await();

               for(int i = 0; i < DRAWINGS; i++) {
                  int control = (i * 3 + offset) % CONTROLS;
                  different += draw(control) == alone[control] ? 0 : 1;
               }

               return different;
            }));
         }

         int different = 0;

         for(Future<Integer> result : results) {
            different += result.get(2, TimeUnit.MINUTES);
         }

         assertEquals(0, different, "of " + THREADS * DRAWINGS + " drawings");
      }
      finally {
         pool.shutdownNow();
      }
   }

   // the pixels of a control; each has its own kind, size and font
   private static int draw(int index) throws Exception {
      Viewsheet vs = new Viewsheet();
      boolean radio = index % 2 == 0;
      VSCompound control = radio ? new VSRadioButton(vs) : new VSCheckBox(vs);
      ListInputVSAssemblyInfo info =
         radio ? new RadioButtonVSAssemblyInfo() : new CheckBoxVSAssemblyInfo();
      info.setValues(new Object[] { "a", "b", "c" });
      info.setLabels(new String[] { "Alpha " + index, "Beta gamma", "Delta" });
      info.setFormats(new VSCompositeFormat[] {
         new VSCompositeFormat(), new VSCompositeFormat(), new VSCompositeFormat() });
      info.setCellHeight(18 + 3 * (index % 5));
      info.setPixelSize(new Dimension(160 + 10 * index, 120));
      ((CompoundVSAssemblyInfo) info).setTitleVisibleValue(false);
      VSCompositeFormat format = new VSCompositeFormat();
      format.getUserDefinedFormat().setFont(new Font("Arial", Font.PLAIN, 10 + index % 5 * 3));
      info.getFormatInfo().setFormat(new TableDataPath(-1, TableDataPath.DETAIL), format);
      control.setTheme(new FlexTheme("granite"));
      control.setAssemblyInfo(info);
      BufferedImage image = (BufferedImage) control.getImage();
      return Arrays.hashCode(image.getRGB(
         0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth()));
   }

   private static final int CONTROLS = 10;
   private static final int THREADS = 8;
   private static final int DRAWINGS = 500;
}
