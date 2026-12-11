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
package inetsoft.util.config;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82611: {@link InetsoftConfig#save(InetsoftConfig, Path)} must create the config directory
 * when it does not exist yet (e.g. a clean build), instead of failing to write the temp file.
 */
@Tag("core")
class InetsoftConfigSaveTest {
   @TempDir
   Path tempDir;

   @Test
   void saveCreatesMissingParentDirectories() {
      Path file = tempDir.resolve("missing").resolve("sub").resolve("inetsoft.yaml");

      InetsoftConfig.save(InetsoftConfig.createDefault(tempDir), file);

      assertTrue(Files.isDirectory(file.getParent()));
      assertTrue(Files.isRegularFile(file));
      assertTrue(file.toFile().length() > 0);
      assertFalse(Files.exists(file.resolveSibling("inetsoft.yaml.tmp")));
   }

   @Test
   void saveOverwritesExistingFileInExistingDirectory() throws Exception {
      Path file = tempDir.resolve("inetsoft.yaml");
      Files.writeString(file, "old: content");

      InetsoftConfig.save(InetsoftConfig.createDefault(tempDir), file);

      assertTrue(Files.isRegularFile(file));
      assertFalse(Files.readString(file).contains("old: content"));
      assertFalse(Files.exists(tempDir.resolve("inetsoft.yaml.tmp")));
   }
}
