package com.eyesofter.seguridad;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Cifrado de datos clínicos (C-RC-04) COMPATIBLE con el portal web y el servidor.
 *
 * <p>Es la versión en Java de {@code EyesofterWeb/Seguridad/CifradoDatos.cs}. Tiene que producir
 * exactamente el mismo formato; si no, la web no podría leer lo que guarde el escritorio:</p>
 * <pre>
 *   "v1:" + Base64( nonce[12 bytes] || texto cifrado || etiqueta[16 bytes] )
 * </pre>
 * <ul>
 *   <li><b>AES-256-GCM</b>: AES con llave de 32 bytes en modo GCM. Además de ocultar el dato,
 *       GCM agrega una "etiqueta" que detecta si alguien lo modificó en la base.</li>
 *   <li><b>nonce</b>: 12 bytes aleatorios nuevos en cada cifrado. Así el mismo texto ("20/20")
 *       produce un resultado distinto cada vez y nadie puede adivinarlo comparando.</li>
 *   <li>En Java, {@code Cipher} con GCM devuelve el cifrado y la etiqueta ya pegados
 *       (cifrado || etiqueta), que es justo el orden que usa la web.</li>
 * </ul>
 * <p>La llave es la variable {@code EYESOFTER_CLAVE_DATOS} del portal (32 bytes en Base64).</p>
 */
public final class CifradoDatos {

    private static final String PREFIJO = "v1:";
    private static final int TAM_NONCE = 12;
    private static final int TAM_ETIQUETA_BITS = 128; // 16 bytes
    private static final SecureRandom ALEATORIO = new SecureRandom();

    private final SecretKeySpec llave;

    public CifradoDatos(String llaveBase64) {
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(llaveBase64.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("La llave de cifrado no está en Base64.");
        }
        if (bytes.length != 32)
            throw new IllegalArgumentException("La llave de cifrado debe ser de 32 bytes en Base64 (tiene " + bytes.length + ").");
        this.llave = new SecretKeySpec(bytes, "AES");
    }

    /** Cifra un texto. {@code null} se queda como {@code null} (igual que en la web). */
    public String cifrar(String texto) {
        if (texto == null) return null;
        try {
            byte[] nonce = new byte[TAM_NONCE];
            ALEATORIO.nextBytes(nonce);
            Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
            aes.init(Cipher.ENCRYPT_MODE, llave, new GCMParameterSpec(TAM_ETIQUETA_BITS, nonce));
            byte[] cifradoYEtiqueta = aes.doFinal(texto.getBytes(StandardCharsets.UTF_8));
            byte[] paquete = new byte[nonce.length + cifradoYEtiqueta.length];
            System.arraycopy(nonce, 0, paquete, 0, nonce.length);
            System.arraycopy(cifradoYEtiqueta, 0, paquete, nonce.length, cifradoYEtiqueta.length);
            return PREFIJO + Base64.getEncoder().encodeToString(paquete);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo cifrar el dato.", e);
        }
    }

    /**
     * Descifra un valor. Si no empieza con "v1:" es un dato anterior al cifrado y se devuelve tal cual.
     * Lanza {@link IllegalStateException} si la llave no es la correcta o el dato fue alterado.
     */
    public String descifrar(String valor) {
        if (valor == null || !valor.startsWith(PREFIJO)) return valor;
        try {
            byte[] paquete = Base64.getDecoder().decode(valor.substring(PREFIJO.length()));
            Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
            aes.init(Cipher.DECRYPT_MODE, llave, new GCMParameterSpec(TAM_ETIQUETA_BITS, paquete, 0, TAM_NONCE));
            byte[] claro = aes.doFinal(paquete, TAM_NONCE, paquete.length - TAM_NONCE);
            return new String(claro, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("No se pudo descifrar: la llave no es la correcta o el dato fue alterado.", e);
        }
    }
}
