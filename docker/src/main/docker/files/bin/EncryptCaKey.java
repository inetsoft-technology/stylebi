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

import javax.crypto.*;
import javax.crypto.spec.*;
import java.io.*;
import java.math.BigInteger;
import java.nio.file.*;
import java.security.*;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Writes a private key of a PKCS12 key store to an encrypted PEM file. It is started from its source
 * by {@code create-cluster-ca.sh}, so it can only use the JDK.
 * <p>
 * The key is encrypted with PBES2, AES-256-CBC and PBKDF2 with HMAC-SHA-256. FIPS mode rejects a
 * salt of less than 16 bytes, which is what older openssl versions write.
 */
public class EncryptCaKey {
   public static void main(String[] args) throws Exception {
      if(args.length != 4) {
         System.err.println(
            "Usage: EncryptCaKey.java <key store> <password file> <alias> <output file>");
         System.exit(2);
      }

      char[] password = Files.readString(Path.of(args[1])).toCharArray();
      KeyStore keyStore = KeyStore.getInstance("PKCS12");

      try(InputStream in = Files.newInputStream(Path.of(args[0]))) {
         keyStore.load(in, password);
      }

      Key key = keyStore.getKey(args[2], password);

      if(key == null) {
         System.err.println("The key store has no key " + args[2]);
         System.exit(1);
      }

      Files.writeString(Path.of(args[3]), encrypt(key, password));
   }

   private static String encrypt(Key key, char[] password) throws Exception {
      byte[] salt = new byte[16];
      byte[] iv = new byte[16];
      SecureRandom random = new SecureRandom();
      random.nextBytes(salt);
      random.nextBytes(iv);

      String algorithm = "PBEWithHmacSHA256AndAES_256";
      SecretKey secret =
         SecretKeyFactory.getInstance(algorithm).generateSecret(new PBEKeySpec(password));
      Cipher cipher = Cipher.getInstance(algorithm);
      cipher.init(Cipher.ENCRYPT_MODE, secret,
                  new PBEParameterSpec(salt, ITERATIONS, new IvParameterSpec(iv)));

      // EncryptedPrivateKeyInfo of the JDK does not accept the PBES2 parameters, so the structure
      // is written here: SEQUENCE { SEQUENCE { OID, parameters }, OCTET STRING }
      byte[] pbes2 = HexFormat.of().parseHex("06092a864886f70d01050d");
      byte[] der = encode(0x30,
                          encode(0x30, pbes2, cipher.getParameters().getEncoded()),
                          encode(0x04, cipher.doFinal(key.getEncoded())));

      return "-----BEGIN ENCRYPTED PRIVATE KEY-----\n" +
         Base64.getMimeEncoder(64, new byte[] { '\n' }).encodeToString(der) +
         "\n-----END ENCRYPTED PRIVATE KEY-----\n";
   }

   /**
    * Encodes a DER element.
    */
   private static byte[] encode(int tag, byte[]... parts) throws IOException {
      ByteArrayOutputStream body = new ByteArrayOutputStream();

      for(byte[] part : parts) {
         body.write(part);
      }

      int length = body.size();
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      out.write(tag);

      if(length < 128) {
         out.write(length);
      }
      else {
         byte[] bytes = BigInteger.valueOf(length).toByteArray();
         int skip = bytes[0] == 0 ? 1 : 0; // sign byte
         out.write(0x80 | (bytes.length - skip));
         out.write(bytes, skip, bytes.length - skip);
      }

      body.writeTo(out);
      return out.toByteArray();
   }

   private static final int ITERATIONS = 100_000;
}
