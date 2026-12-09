package vrp.engine.io;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.fasterxml.jackson.annotation.JsonAutoDetect;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import vrp.engine.util.Tiempos;

/**
 * Configuración centralizada de Jackson para el motor VRP.
 * <p>
 * Características:
 * - Módulo propio para LocalDate/LocalTime/LocalDateTime: horas compactas ({@code HH:mm[:ss]})
 * - PropertyNamingStrategy LOWER_CAMEL_CASE (consistente con records Java)
 * - Enums serializados en minúscula (ej: "en_camino")
 * - Deserialización tolerante a campos desconocidos (FAIL_ON_UNKNOWN_PROPERTIES = false)
 * - Soporte para tipos polimórficos (sealed interfaces) via @JsonTypeInfo
 * - Records de Java 25 soportados nativamente (sin constructores mutables)
 * - Campos nulos omitidos en serialización
 * - Detección automática de campos en records (incluye getters y fields)
 */
public final class JsonSupport {

    /** Hora de salida/llegada: {@code HH:mm} y, solo si hay segundos, {@code HH:mm:ss}. */
    private static final DateTimeFormatter HORA_CORTA = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter HORA_LARGA = DateTimeFormatter.ofPattern("HH:mm:ss");
    /** Fecha y hora: {@code yyyy-MM-dd'T'HH:mm} y, solo si hay segundos, {@code :ss}. */
    private static final DateTimeFormatter FECHA_HORA_CORTA = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");
    private static final DateTimeFormatter FECHA_HORA_LARGA = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private static final ObjectMapper MAPPER = crear();

    private JsonSupport() {
    }

    /** Mapper compartido para leer y escribir todos los JSON del motor. */
    public static ObjectMapper mapper() {
        return MAPPER;
    }

    /**
     * Configura Jackson con las opciones estándar del motor VRP.
     * <p>
     * Los tipos {@code java.time} se manejan con un módulo propio (y no con {@code JavaTimeModule})
     * para que la escritura sea compacta: una hora sin segundos se escribe como {@code "08:00"} y
     * no como {@code "08:00:00"}, tal como figura en el contrato JSON del motor.
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static ObjectMapper crear() {
        SimpleModule modulo = new SimpleModule("vrp-engine");
        // Los enums viajan en minúscula (por ejemplo "en_camino")
        modulo.addSerializer(Enum.class, new StdSerializer<Enum>(Enum.class) {
            @Override
            public void serialize(Enum valor, JsonGenerator gen, SerializerProvider provider) throws IOException {
                gen.writeString(valor.name().toLowerCase(Locale.ROOT));
            }
        });

        // Fechas y horas: escritura compacta y lectura flexible.
        modulo.addSerializer(LocalDate.class, new StdSerializer<LocalDate>(LocalDate.class) {
            @Override
            public void serialize(LocalDate valor, JsonGenerator gen, SerializerProvider provider) throws IOException {
                gen.writeString(DateTimeFormatter.ISO_LOCAL_DATE.format(valor));
            }
        });
        modulo.addSerializer(LocalTime.class, new StdSerializer<LocalTime>(LocalTime.class) {
            @Override
            public void serialize(LocalTime valor, JsonGenerator gen, SerializerProvider provider) throws IOException {
                gen.writeString(formatearHora(valor));
            }
        });
        modulo.addSerializer(LocalDateTime.class, new StdSerializer<LocalDateTime>(LocalDateTime.class) {
            @Override
            public void serialize(LocalDateTime valor, JsonGenerator gen, SerializerProvider provider)
                    throws IOException {
                gen.writeString(formatearFechaHora(valor));
            }
        });

        modulo.addDeserializer(LocalDate.class, new StdDeserializer<LocalDate>(LocalDate.class) {
            @Override
            public LocalDate deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
                String s = p.getValueAsString();
                return s == null || s.isBlank() ? null : LocalDate.parse(s.trim());
            }
        });
        // Parsing flexible de LocalTime: acepta "8:00", "08:00", "08:00:00"
        modulo.addDeserializer(LocalTime.class, new StdDeserializer<LocalTime>(LocalTime.class) {
            @Override
            public LocalTime deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
                String s = p.getValueAsString();
                return s == null || s.isBlank() ? null : Tiempos.parseHora(s.trim());
            }
        });
        modulo.addDeserializer(LocalDateTime.class, new StdDeserializer<LocalDateTime>(LocalDateTime.class) {
            @Override
            public LocalDateTime deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
                String s = p.getValueAsString();
                return s == null || s.isBlank() ? null : parseFechaHora(s.trim());
            }
        });

        return new ObjectMapper()
                // Detectar campos en records (fields y getters) sin requerir anotaciones
                .setVisibility(PropertyAccessor.ALL, JsonAutoDetect.Visibility.NONE)
                .setVisibility(PropertyAccessor.FIELD, JsonAutoDetect.Visibility.ANY)
                .setVisibility(PropertyAccessor.GETTER, JsonAutoDetect.Visibility.ANY)
                .setVisibility(PropertyAccessor.IS_GETTER, JsonAutoDetect.Visibility.ANY)
                // Estrategia de nombrado consistente: lowerCamelCase (estándar Java records)
                .setPropertyNamingStrategy(com.fasterxml.jackson.databind.PropertyNamingStrategies.LOWER_CAMEL_CASE)
                // Módulos
                .registerModule(modulo)
                // Configuración de serialización
                .configure(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, false) // ISO-8601 string
                .configure(SerializationFeature.INDENT_OUTPUT, true)
                .setSerializationInclusion(JsonInclude.Include.NON_NULL)
                // Configuración de deserialización
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
                .configure(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, true)
                .configure(DeserializationFeature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE, false)
                .configure(MapperFeature.ACCEPT_CASE_INSENSITIVE_ENUMS, true)
                // Permitir deserialización en records sin constructor por defecto
                .configure(MapperFeature.REQUIRE_SETTERS_FOR_GETTERS, false);
    }

    /** Formatea una hora omitiendo los segundos cuando son cero. */
    private static String formatearHora(LocalTime hora) {
        if (hora.getNano() != 0) return DateTimeFormatter.ISO_LOCAL_TIME.format(hora);
        return hora.getSecond() == 0 ? HORA_CORTA.format(hora) : HORA_LARGA.format(hora);
    }

    /** Fecha y hora con segundos solo cuando aportan informacion. */
    private static String formatearFechaHora(LocalDateTime fechaHora) {
        if (fechaHora.getNano() != 0) return DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(fechaHora);
        return fechaHora.getSecond() == 0
                ? FECHA_HORA_CORTA.format(fechaHora)
                : FECHA_HORA_LARGA.format(fechaHora);
    }

    private static LocalDateTime parseFechaHora(String texto) {
        try {
            return LocalDateTime.parse(texto, DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        } catch (DateTimeParseException ignored) {
            // Sigue con los formatos tolerantes.
        }
        DateTimeFormatter[] alternativos = {
                DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm[:ss]"),
                DateTimeFormatter.ofPattern("yyyy-MM-dd'T'H:mm[:ss]"),
        };
        for (DateTimeFormatter formato : alternativos) {
            try {
                return LocalDateTime.parse(texto, formato);
            } catch (DateTimeParseException ignored) {
                // Prueba el siguiente.
            }
        }
        throw new IllegalArgumentException("Fecha y hora invalida: " + texto);
    }
}
