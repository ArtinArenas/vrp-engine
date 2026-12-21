package vrp.engine.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vrp.engine.model.ContextoOperativo;
import vrp.engine.model.Deposito;
import vrp.engine.model.ProblemaVRP;
import vrp.engine.model.Vehiculo;
import vrp.engine.testsupport.Problemas;

class JsonProblemReaderTest {

    @TempDir
    Path temp;

    private static final String JSON_COMPLETO = """
            {
              "fecha": "2026-10-26",
              "depositos": [
                { "id": "D1", "nombre": "Central",
                  "coordenada": { "lat": -34.6410, "lon": -58.5900 },
                  "ventanaDesde": "06:00", "ventanaHasta": "22:00", "estadiaMin": 30 }
              ],
              "vehiculos": [
                { "id": "V1", "nombre": "Camion 1", "capacidad": 20,
                  "horaSalida": "08:00", "horaFin": "18:00",
                  "depositoSalidaId": "D1", "depositoLlegadaId": "D1", "maxViajes": 2 }
              ],
              "entregas": [
                { "id": "E1", "nombre": "Juan Perez",
                  "coordenada": { "lat": -34.6412, "lon": -58.5923 },
                  "demanda": 3, "servicioMin": 10,
                  "ventana": { "desde": "09:00", "hasta": "12:30" }, "prioridad": 2 }
              ]
            }
            """;

    @Test
    void leeUnJsonCompleto() throws IOException {
        Path archivo = temp.resolve("problema.json");
        Files.writeString(archivo, JSON_COMPLETO);

        ResultadoLectura lectura = new JsonProblemReader().leer(archivo, null);

        assertTrue(lectura.valido(), () -> "errores: " + lectura.errores());
        ProblemaVRP p = lectura.problema();
        assertEquals(LocalDate.of(2026, 10, 26), p.fecha());
        assertEquals(1, p.depositos().size());
        assertEquals(LocalTime.of(6, 0), p.depositos().get(0).ventanaDesde());
        assertEquals(30, p.depositos().get(0).estadiaMin());
        assertEquals(2, p.vehiculos().get(0).maxViajes());
        assertEquals(3, p.entregas().get(0).demanda());
        assertEquals(LocalTime.of(12, 30), p.entregas().get(0).ventana().hasta());
        assertEquals(2, p.entregas().get(0).prioridad());
    }

    @Test
    void elOrdenDeLosCamposNoImporta() throws IOException {
        Path archivo = temp.resolve("otro-orden.json");
        Files.writeString(archivo, """
                {
                  "entregas": [ { "coordenada": { "lon": -58.5, "lat": -34.6 }, "id": "E1" } ],
                  "vehiculos": [ { "horaSalida": "8:00", "id": "V1", "capacidad": 5 } ],
                  "depositos": [ { "id": "D1", "coordenada": { "lat": -34.6, "lon": -58.5 } } ],
                  "fecha": "2026-10-26"
                }
                """);

        ResultadoLectura lectura = new JsonProblemReader().leer(archivo, null);

        assertTrue(lectura.valido(), () -> "errores: " + lectura.errores());
        assertEquals("E1", lectura.problema().entregas().get(0).id());
        assertEquals(LocalTime.of(8, 0), lectura.problema().vehiculos().get(0).horaSalida());
        assertEquals(1, lectura.problema().entregas().get(0).prioridad(), "prioridad por defecto");
    }

    @Test
    void losCamposDesconocidosNoRompenLaLectura() throws IOException {
        Path archivo = temp.resolve("extra.json");
        Files.writeString(archivo, """
                { "fecha": "2026-10-26", "campoNuevo": true,
                  "depositos": [ { "id": "D1", "coordenada": { "lat": -34.6, "lon": -58.5 }, "extra": 1 } ],
                  "vehiculos": [ { "id": "V1", "capacidad": 5, "horaSalida": "08:00" } ],
                  "entregas": [] }
                """);
        assertTrue(new JsonProblemReader().leer(archivo, null).valido());
    }

    @Test
    void completaConElContextoLoQueFaltaEnElArchivo() throws IOException {
        Path archivo = temp.resolve("solo-entregas.json");
        Files.writeString(archivo, """
                { "entregas": [ { "id": "E1", "coordenada": { "lat": -34.61, "lon": -58.51 } } ] }
                """);
        ContextoOperativo contexto = new ContextoOperativo(LocalDate.of(2026, 11, 2),
                List.of(Problemas.deposito("D1", -34.6, -58.5)),
                List.of(Problemas.vehiculo("V1", 10)));

        ResultadoLectura lectura = new JsonProblemReader().leer(archivo, contexto);

        assertTrue(lectura.valido(), () -> "errores: " + lectura.errores());
        assertEquals(LocalDate.of(2026, 11, 2), lectura.problema().fecha());
        assertEquals(1, lectura.problema().depositos().size());
        assertEquals(1, lectura.problema().vehiculos().size());
        assertEquals(1, lectura.problema().entregas().size());
    }

    @Test
    void elArchivoTienePrioridadSobreElContexto() throws IOException {
        Path archivo = temp.resolve("completo.json");
        Files.writeString(archivo, JSON_COMPLETO);
        ContextoOperativo contexto = new ContextoOperativo(LocalDate.of(2020, 1, 1),
                List.of(Problemas.deposito("D9", -1, -1)),
                List.of(Problemas.vehiculo("V9", 1)));

        ProblemaVRP p = new JsonProblemReader().leer(archivo, contexto).problema();

        assertEquals(LocalDate.of(2026, 10, 26), p.fecha());
        assertEquals("D1", p.depositos().get(0).id());
        assertEquals("V1", p.vehiculos().get(0).id());
    }

    @Test
    void unJsonMalFormadoEsUnErrorDeLecturaYNoUnaExcepcion() throws IOException {
        Path archivo = temp.resolve("roto.json");
        Files.writeString(archivo, "{ \"fecha\": ");

        ResultadoLectura lectura = new JsonProblemReader().leer(archivo, null);

        assertNull(lectura.problema());
        assertFalse(lectura.valido());
        assertTrue(lectura.errores().get(0).mensaje().startsWith("JSON invalido"));
        assertEquals("roto.json", lectura.errores().get(0).referencia());
    }

    @Test
    void unJsonNullEsUnErrorDeLectura() throws IOException {
        Path archivo = temp.resolve("nulo.json");
        Files.writeString(archivo, "null");
        ResultadoLectura lectura = new JsonProblemReader().leer(archivo, null);
        assertNull(lectura.problema());
        assertTrue(lectura.errores().get(0).mensaje().contains("se esperaba un objeto"));
    }

    @Test
    void unaEntregaSinCoordenadaSeInformaComoJsonInvalido() throws IOException {
        Path archivo = temp.resolve("sin-coordenada.json");
        Files.writeString(archivo, """
                { "fecha": "2026-10-26",
                  "depositos": [ { "id": "D1", "coordenada": { "lat": -34.6, "lon": -58.5 } } ],
                  "vehiculos": [ { "id": "V1", "capacidad": 5, "horaSalida": "08:00" } ],
                  "entregas": [ { "id": "E1", "demanda": 1 } ] }
                """);
        ResultadoLectura lectura = new JsonProblemReader().leer(archivo, null);
        assertNull(lectura.problema());
        assertTrue(lectura.errores().get(0).mensaje().startsWith("JSON invalido"));
    }

    @Test
    void unJsonValidoSinFechaNiFlotaInformaLosErroresDeValidacion() throws IOException {
        Path archivo = temp.resolve("incompleto.json");
        Files.writeString(archivo, "{ \"entregas\": [] }");

        ResultadoLectura lectura = new JsonProblemReader().leer(archivo, null);

        assertNotNull(lectura.problema());
        assertFalse(lectura.valido());
        assertTrue(lectura.errores().stream().anyMatch(e -> e.mensaje().contains("Falta la fecha")));
    }

    @Test
    void leeDesdeTextoParaUnaApi() {
        ResultadoLectura lectura = new JsonProblemReader().leerTexto(JSON_COMPLETO, null);
        assertTrue(lectura.valido());
        assertEquals(1, lectura.problema().entregas().size());
    }

    @Test
    void leeLasClasesDeLasEntregasYLasIncompatibilidades() {
        String json = JSON_COMPLETO
                .replace("\"prioridad\": 2 }", "\"prioridad\": 2, \"clases\": [\"alimento\", \"Lacteos\"] }")
                .replace("\"entregas\": [", "\"incompatibilidades\": [ { \"clase\": \"toxico\", \"otra\": \"ALIMENTO\" } ],\n  \"entregas\": [");

        ResultadoLectura lectura = new JsonProblemReader().leerTexto(json, null);

        assertTrue(lectura.valido(), () -> "errores: " + lectura.errores());
        assertEquals(java.util.Set.of("ALIMENTO", "LACTEOS"), lectura.problema().entregas().get(0).clases());
        assertEquals(List.of(new vrp.engine.model.Incompatibilidad("ALIMENTO", "TOXICO")),
                lectura.problema().incompatibilidades());
    }

    @Test
    void sinClasesNiIncompatibilidadesQuedanVacias() {
        ResultadoLectura lectura = new JsonProblemReader().leerTexto(JSON_COMPLETO, null);
        assertTrue(lectura.problema().entregas().get(0).clases().isEmpty());
        assertTrue(lectura.problema().incompatibilidades().isEmpty());
    }

    @Test
    void elTextoMalFormadoTambienSeInforma() {
        ResultadoLectura lectura = new JsonProblemReader().leerTexto("{} roto", null);
        assertNull(lectura.problema());
        assertEquals("json", lectura.errores().get(0).referencia());
    }

    @Test
    void reconoceLaExtensionSinImportarMayusculas() {
        JsonProblemReader lector = new JsonProblemReader();
        assertTrue(lector.soporta(Path.of("problema.JSON")));
        assertFalse(lector.soporta(Path.of("problema.csv")));
    }
}
