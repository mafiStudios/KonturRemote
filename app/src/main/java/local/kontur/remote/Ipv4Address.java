package local.kontur.remote;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;

/** Strict IPv4 literal parser for a user-entered DSP address. */
public final class Ipv4Address {
    private Ipv4Address() {}

    public static InetAddress parse(String value) throws IOException {
        if (value == null) throw new IOException("Укажи IPv4-адрес процессора");
        String text = value.trim();
        String[] parts = text.split("\\.", -1);
        if (parts.length != 4) {
            throw new IOException("Нужен числовой IPv4-адрес, например 192.168.1.10");
        }

        byte[] address = new byte[4];
        for (int i = 0; i < 4; i++) {
            String part = parts[i];
            if (part.length() < 1 || part.length() > 3) {
                throw new IOException("Некорректный IPv4-адрес: " + text);
            }
            for (int j = 0; j < part.length(); j++) {
                char ch = part.charAt(j);
                if (ch < '0' || ch > '9') {
                    throw new IOException("Адрес должен содержать только цифры и точки: " + text);
                }
            }
            int octet;
            try {
                octet = Integer.parseInt(part);
            } catch (NumberFormatException e) {
                throw new IOException("Некорректный октет IPv4-адреса: " + part, e);
            }
            if (octet < 0 || octet > 255) {
                throw new IOException("Октет IPv4 должен быть в диапазоне 0–255: " + part);
            }
            address[i] = (byte) octet;
        }

        int first = address[0] & 0xff;
        boolean allZero = (address[0] | address[1] | address[2] | address[3]) == 0;
        if (allZero || first == 127 || first >= 224) {
            throw new IOException("Этот IPv4-адрес нельзя использовать как адрес DSP: " + text);
        }
        try {
            return InetAddress.getByAddress(address);
        } catch (UnknownHostException impossible) {
            throw new IOException("Не удалось разобрать IPv4-адрес", impossible);
        }
    }
}
