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
package inetsoft.util;

import org.bouncycastle.asn1.nist.NISTObjectIdentifiers;
import org.bouncycastle.asn1.pkcs.*;
import org.bouncycastle.openssl.PEMParser;
import org.bouncycastle.pkcs.PKCS8EncryptedPrivateKeyInfo;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.*;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs {@code create-cluster-ca.sh} of the docker module. The tests are skipped if there is no bash.
 * {@code ClusterCaFipsTest} of the core module loads the result in FIPS mode.
 */
class CreateClusterCaScriptTest {
   @TempDir
   static Path sharedDir;
   @TempDir
   Path tempDir;

   private static String bash;
   private static Path script;
   private static Path sharedCa;
   private static Result sharedResult;
   private static final BouncyCastleSSLCertificateHelper helper =
      new BouncyCastleSSLCertificateHelper();

   @BeforeAll
   static void createSharedCa() throws Exception {
      bash = findBash();
      Assumptions.assumeTrue(bash != null, "bash is not installed");
      script = findScript();
      sharedCa = sharedDir.resolve("ca");
      sharedResult = run(Map.of(), sharedCa.toString());
      assertEquals(0, sharedResult.exitCode(), sharedResult.output());
   }

   @Test
   void createsUsableCa() throws Exception {
      assertEquals(Set.of(CERTIFICATE, KEY, PASSWORD), list(sharedCa));

      X509Certificate certificate = assertMatchingCa(sharedCa);
      assertTrue(((RSAPublicKey) certificate.getPublicKey()).getModulus().bitLength() >= 2048);
      assertEquals("SHA256withRSA", certificate.getSigAlgName());
      assertEquals(0, certificate.getBasicConstraints());
      assertTrue(certificate.getKeyUsage()[5], "keyCertSign");
      assertEquals("CN=StyleBI Cluster CA,O=StyleBI",
                   certificate.getSubjectX500Principal().getName());
      assertEquals(3650, days(certificate));
      assertNoSecret(sharedResult.output(), sharedCa);
   }

   @Test
   void passwordIsOneLineWithoutLineEnd() throws Exception {
      assertTrue(Files.readString(sharedCa.resolve(PASSWORD)).matches("[0-9a-f]{32}"));
   }

   // FIPS mode rejects a PBKDF2 salt of less than 16 bytes
   @Test
   void keyIsEncryptedForFips() throws Exception {
      try(PEMParser parser = new PEMParser(Files.newBufferedReader(sharedCa.resolve(KEY)))) {
         PKCS8EncryptedPrivateKeyInfo info =
            assertInstanceOf(PKCS8EncryptedPrivateKeyInfo.class, parser.readObject());
         assertEquals(PKCSObjectIdentifiers.id_PBES2,
                      info.getEncryptionAlgorithm().getAlgorithm());
         PBES2Parameters pbes2 =
            PBES2Parameters.getInstance(info.getEncryptionAlgorithm().getParameters());
         assertEquals(NISTObjectIdentifiers.id_aes256_CBC,
                      pbes2.getEncryptionScheme().getAlgorithm());
         PBKDF2Params pbkdf2 =
            PBKDF2Params.getInstance(pbes2.getKeyDerivationFunc().getParameters());
         assertEquals(PKCSObjectIdentifiers.id_hmacWithSHA256, pbkdf2.getPrf().getAlgorithm());
         assertTrue(pbkdf2.getSalt().length >= 16);
      }
   }

   @Test
   void defaultHelperCreatesNodeCertificate() throws Exception {
      char[] password = Files.readString(sharedCa.resolve(PASSWORD)).toCharArray();
      X509Certificate issuer = helper.loadCertificateFile(sharedCa.resolve(CERTIFICATE).toString());
      PrivateKey issuerKey =
         helper.loadPrivateKeyFile(sharedCa.resolve(KEY).toString(), password);
      String subject = helper.getChildDN(issuer, "127.0.0.1");
      SSLCertificateHelper.CertificateAndKey node =
         helper.generateCertificate(issuer, issuerKey, subject, password);

      node.certificate().verify(issuer.getPublicKey());
      Path keyStore = tempDir.resolve("node.jks");
      Path trustStore = tempDir.resolve("trust.jks");
      helper.saveKeyStore(
         keyStore.toString(), node.certificate(), node.privateKey(), issuer, password);
      helper.saveKeyStore(trustStore.toString(), issuer, password);
      assertTrue(Files.size(keyStore) > 0);
      assertTrue(Files.size(trustStore) > 0);
   }

   @Test
   void filesArePrivate() throws Exception {
      Assumptions.assumeTrue(
         FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
      assertEquals("rw-------", permissions(KEY));
      assertEquals("rw-------", permissions(PASSWORD));
      assertEquals("rw-r--r--", permissions(CERTIFICATE));
   }

   @Test
   void keepsCompleteCa() throws Exception {
      Path dir = copySharedCa(CERTIFICATE, KEY, PASSWORD);
      Map<String, String> before = snapshot(dir);
      Result result = run(Map.of(), dir.toString(), "--days", "10", "--subject", "CN=Other");

      assertEquals(0, result.exitCode(), result.output());
      assertTrue(result.output().contains("kept"), result.output());
      assertEquals(before, snapshot(dir));
   }

   @ParameterizedTest
   @ValueSource(strings = {
      CERTIFICATE, KEY, PASSWORD, CERTIFICATE + " " + KEY, CERTIFICATE + " " + PASSWORD,
      KEY + " " + PASSWORD
   })
   void refusesPartialCa(String existing) throws Exception {
      Set<String> present = Set.of(existing.split(" "));
      Path dir = copySharedCa(present.toArray(new String[0]));
      Map<String, String> before = snapshot(dir);
      Result result = run(Map.of(), dir.toString());

      assertEquals(1, result.exitCode(), result.output());
      assertEquals(before, snapshot(dir));
      assertNoSecret(result.output(), sharedCa);

      String missing = result.output().lines()
         .filter(line -> line.contains("missing:"))
         .findFirst().orElseThrow();

      for(String file : List.of(CERTIFICATE, KEY, PASSWORD)) {
         assertEquals(!present.contains(file), missing.contains(file), missing);
      }
   }

   @Test
   void refusesEmptyFile() throws Exception {
      Path dir = copySharedCa(CERTIFICATE, KEY);
      Files.createFile(dir.resolve(PASSWORD));
      Map<String, String> before = snapshot(dir);
      Result result = run(Map.of(), dir.toString());

      assertEquals(1, result.exitCode(), result.output());
      assertTrue(result.output().contains(PASSWORD + "(empty)"), result.output());
      assertEquals(before, snapshot(dir));
   }

   @Test
   void usesOptions() throws Exception {
      Path dir = tempDir.resolve("a dir with spaces");
      Result result = run(
         Map.of(), "--days", "30", dir.toString(), "--subject", "CN=My CA, OU=Test, O=Example");

      assertEquals(0, result.exitCode(), result.output());
      X509Certificate certificate = assertMatchingCa(dir);
      assertEquals(30, days(certificate));
      assertEquals("CN=My CA,OU=Test,O=Example",
                   certificate.getSubjectX500Principal().getName());
      assertNotEquals(Files.readString(sharedCa.resolve(PASSWORD)),
                      Files.readString(dir.resolve(PASSWORD)));
   }

   @Test
   void rejectsBadArguments() throws Exception {
      String dir = tempDir.resolve("ca").toString();
      List<List<String>> calls = List.of(
         List.of(), List.of(dir, "--days", "0"), List.of(dir, "--days", "ten"),
         List.of(dir, "--days"), List.of(dir, "--subject", "O=StyleBI"),
         List.of(dir, "--subject", "CN="), List.of(dir, "--other"), List.of(dir, "second"));

      for(List<String> arguments : calls) {
         Result result = run(Map.of(), arguments.toArray(new String[0]));
         assertEquals(2, result.exitCode(), arguments + ": " + result.output());
         assertTrue(result.output().contains("Usage:"), result.output());
      }

      assertFalse(Files.exists(Paths.get(dir)));
   }

   @ParameterizedTest
   @ValueSource(strings = { "keytool", "java" })
   void failureLeavesNothingBehind(String failing) throws Exception {
      Path dir = tempDir.resolve("ca");
      Path home = createJavaHome(failing, "echo simulated failure >&2; exit 3");
      Result result = run(Map.of("JAVA_HOME", home.toString()), dir.toString());

      assertEquals(1, result.exitCode(), result.output());
      assertTrue(result.output().contains("simulated failure"), result.output());
      assertTrue(result.output().contains("ERROR:"), result.output());
      assertEquals(Set.of(), list(dir));
   }

   @Test
   void missingJdkIsReported() throws Exception {
      Path dir = tempDir.resolve("ca");
      Result result = run(
         Map.of("JAVA_HOME", tempDir.resolve("none").toString()), dir.toString());

      assertEquals(1, result.exitCode(), result.output());
      assertTrue(result.output().contains("ERROR:"), result.output());
      assertEquals(Set.of(), list(dir));
   }

   @Test
   void nextRunSucceedsAfterKill() throws Exception {
      Path dir = tempDir.resolve("ca");
      Path home = createJavaHome("java", "kill -9 $PPID");
      Result killed = run(Map.of("JAVA_HOME", home.toString()), dir.toString());
      assertNotEquals(0, killed.exitCode(), killed.output());
      assertTrue(Collections.disjoint(list(dir), Set.of(CERTIFICATE, KEY, PASSWORD)));

      Result result = run(Map.of(), dir.toString());
      assertEquals(0, result.exitCode(), result.output());
      assertMatchingCa(dir);

      if(hasFlock()) {
         assertEquals(Set.of(CERTIFICATE, KEY, PASSWORD), list(dir));
      }
   }

   @Test
   void passwordIsNotAnArgument() throws Exception {
      Path dir = tempDir.resolve("ca");
      Path log = tempDir.resolve("arguments.log");
      Path home = createJavaHome(null, "printf '%s\\n' \"$@\" >> \"$ARGUMENT_LOG\"");
      Result result = run(
         Map.of("JAVA_HOME", home.toString(), "ARGUMENT_LOG", log.toString().replace('\\', '/')),
         dir.toString());

      assertEquals(0, result.exitCode(), result.output());
      String arguments = Files.readString(log);
      assertTrue(arguments.contains("-genkeypair"), arguments);
      assertTrue(arguments.contains("EncryptCaKey.java"), arguments);
      assertNoSecret(arguments, dir);
      assertNoSecret(result.output(), dir);
   }

   @ParameterizedTest
   @ValueSource(ints = { 2, 10 })
   void concurrentRunsCreateOneCa(int count) throws Exception {
      Assumptions.assumeTrue(hasFlock(), "flock is not installed");

      for(int i = 0; i < 3; i++) {
         Path dir = tempDir.resolve("ca" + i);

         for(Result result : runConcurrently(count, Map.of(), dir)) {
            assertEquals(0, result.exitCode(), result.output());
         }

         assertEquals(Set.of(CERTIFICATE, KEY, PASSWORD), list(dir));
         assertMatchingCa(dir);
      }
   }

   // Some network file systems have no locks. Not every run can succeed there, but the files must
   // come from one run, and a run that succeeds must leave a complete CA.
   @Test
   void concurrentRunsWithoutLockDoNotMixFiles() throws Exception {
      Path bin = Files.createDirectories(tempDir.resolve("bin"));
      writeScript(bin.resolve("flock"), "exit 1");
      Map<String, String> environment = Map.of(
         "PATH", bin + File.pathSeparator + System.getenv("PATH"));

      for(int i = 0; i < 2; i++) {
         Path dir = tempDir.resolve("ca" + i);
         List<Result> results = runConcurrently(3, environment, dir);

         assertTrue(results.stream().anyMatch(r -> r.exitCode() == 0), results.toString());
         assertEquals(Set.of(CERTIFICATE, KEY, PASSWORD), list(dir));
         assertMatchingCa(dir);
      }
   }

   // The assembly of the docker module replaces property references, and bash needs LF line ends
   @Test
   void filesAreSafeToPackage() throws Exception {
      for(Path file : List.of(script, script.resolveSibling("EncryptCaKey.java"))) {
         String content = Files.readString(file);
         assertFalse(content.contains("\r"), file + " has CR characters");
         assertFalse(content.matches("(?s).*\\$\\{[\\w.]+}.*"),
                     file + " has a reference that Maven could replace");
      }
   }

   private static X509Certificate assertMatchingCa(Path dir) throws Exception {
      char[] password = Files.readString(dir.resolve(PASSWORD)).toCharArray();
      X509Certificate certificate =
         helper.loadCertificateFile(dir.resolve(CERTIFICATE).toString());
      PrivateKey key = helper.loadPrivateKeyFile(dir.resolve(KEY).toString(), password);

      byte[] data = "data".getBytes(StandardCharsets.US_ASCII);
      Signature signer = Signature.getInstance("SHA256withRSA");
      signer.initSign(key);
      signer.update(data);
      byte[] signature = signer.sign();
      signer.initVerify(certificate.getPublicKey());
      signer.update(data);
      assertTrue(signer.verify(signature), "The key does not match the certificate");
      certificate.verify(certificate.getPublicKey());
      return certificate;
   }

   private static void assertNoSecret(String text, Path dir) throws Exception {
      // not part of the assertion message, which would print the secret
      assertFalse(text.contains(Files.readString(dir.resolve(PASSWORD))), "contains the password");

      for(String line : Files.readAllLines(dir.resolve(KEY))) {
         assertFalse(!line.startsWith("-----") && text.contains(line), "contains the key");
      }
   }

   private static long days(X509Certificate certificate) {
      return ChronoUnit.DAYS.between(
         certificate.getNotBefore().toInstant(), certificate.getNotAfter().toInstant());
   }

   private static String permissions(String file) throws IOException {
      return PosixFilePermissions.toString(Files.getPosixFilePermissions(sharedCa.resolve(file)));
   }

   private static Set<String> list(Path dir) throws IOException {
      try(Stream<Path> files = Files.list(dir)) {
         return new TreeSet<>(files.map(f -> f.getFileName().toString()).toList());
      }
   }

   private static Map<String, String> snapshot(Path dir) throws Exception {
      Map<String, String> snapshot = new TreeMap<>();

      for(String file : list(dir)) {
         byte[] hash = MessageDigest.getInstance("SHA-256")
            .digest(Files.readAllBytes(dir.resolve(file)));
         snapshot.put(file, HexFormat.of().formatHex(hash) + " " +
            Files.getLastModifiedTime(dir.resolve(file)));
      }

      return snapshot;
   }

   private Path copySharedCa(String... files) throws IOException {
      Path dir = Files.createDirectories(tempDir.resolve("ca"));

      for(String file : files) {
         Files.copy(sharedCa.resolve(file), dir.resolve(file));
         Files.setLastModifiedTime(dir.resolve(file), FileTime.fromMillis(1_700_000_000_000L));
      }

      return dir;
   }

   /**
    * Creates a Java home with scripts in place of {@code java} and {@code keytool}.
    *
    * @param command the program that only runs {@code action}, or {@code null} if both programs run
    *                {@code action} and then the real program.
    * @param action  the shell command to run.
    */
   private Path createJavaHome(String command, String action) throws IOException {
      Path home = tempDir.resolve("java-home");
      Path bin = Files.createDirectories(home.resolve("bin"));
      String realBin = Paths.get(System.getProperty("java.home"), "bin")
         .toString().replace('\\', '/');

      for(String name : List.of("java", "keytool")) {
         String start = "exec \"" + realBin + "/" + name + "\" \"$@\"";
         writeScript(bin.resolve(name), command == null ? action + "\n" + start :
            command.equals(name) ? action : start);
      }

      return home;
   }

   private static void writeScript(Path file, String content) throws IOException {
      Files.writeString(file, "#!/usr/bin/env bash\n" + content + "\n");
      assertTrue(file.toFile().setExecutable(true));
   }

   private static List<Result> runConcurrently(int count, Map<String, String> environment, Path dir)
      throws Exception
   {
      ExecutorService executor = Executors.newFixedThreadPool(count);

      try {
         List<Callable<Result>> tasks =
            Collections.nCopies(count, () -> run(environment, dir.toString()));
         List<Result> results = new ArrayList<>();

         for(Future<Result> future : executor.invokeAll(tasks)) {
            results.add(future.get());
         }

         return results;
      }
      finally {
         executor.shutdownNow();
      }
   }

   private static Result run(Map<String, String> environment, String... arguments)
      throws Exception
   {
      List<String> command = new ArrayList<>(List.of(bash, script.toString()));
      command.addAll(List.of(arguments));
      return execute(environment, command);
   }

   private static Result execute(Map<String, String> environment, List<String> command)
      throws Exception
   {
      Path output = Files.createTempFile(sharedDir, "output", ".txt");
      ProcessBuilder builder = new ProcessBuilder(command)
         .redirectErrorStream(true)
         .redirectOutput(output.toFile());
      builder.environment().put("JAVA_HOME", System.getProperty("java.home"));
      // on Windows the name of the variable is Path
      environment.keySet().forEach(
         name -> builder.environment().keySet().removeIf(name::equalsIgnoreCase));
      builder.environment().putAll(environment);
      Process process = builder.start();

      try {
         assertTrue(process.waitFor(2, TimeUnit.MINUTES), "The script did not end");
      }
      finally {
         process.destroyForcibly();
      }

      return new Result(process.exitValue(), Files.readString(output));
   }

   private static boolean hasFlock() throws Exception {
      return execute(Map.of(), List.of(bash, "-c", "command -v flock")).exitCode() == 0;
   }

   private static Path findScript() {
      for(Path dir = Paths.get("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
         Path file = dir.resolve("docker/src/main/docker/files/bin/create-cluster-ca.sh");

         if(Files.exists(file)) {
            return file;
         }
      }

      return fail("create-cluster-ca.sh was not found");
   }

   /**
    * Finds bash. On Windows this is the one of Git: the bash.exe of the system directory starts WSL.
    */
   private static String findBash() {
      boolean windows = File.separatorChar == '\\';

      for(String entry : System.getenv("PATH").split(File.pathSeparator)) {
         File file = new File(entry, windows ? "git.exe" : "bash");

         if(!file.isFile()) {
            continue;
         }

         if(!windows) {
            return file.getPath();
         }

         // git.exe is in cmd, bin or mingw64\bin
         for(File dir = file.getParentFile(); dir != null; dir = dir.getParentFile()) {
            File gitBash = new File(dir, "bin\\bash.exe");

            if(gitBash.isFile()) {
               return gitBash.getPath();
            }
         }
      }

      return null;
   }

   private record Result(int exitCode, String output) {
   }

   private static final String CERTIFICATE = "cluster-ca.crt";
   private static final String KEY = "cluster-ca.key";
   private static final String PASSWORD = "cluster-ca.password";
}
