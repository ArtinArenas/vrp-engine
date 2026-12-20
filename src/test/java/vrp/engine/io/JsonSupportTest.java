package vrp.engine.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import vrp.engine.model.Coordenada;
import vrp.engine.model.Deposito;
import vrp.engine.model.Entrega;
import vrp.engine.model.EstadoParada;
import vrp.engine.model.ProblemaVRP;
import vrp.engine.model.Vehiculo;
import vrp.engine.model.VentanaHoraria;
import vrp.engine.plan.EstadoPlan;
import vrp.engine.plan.PlanDeRuteo;
import vrp.engine.resultado.PlanGenerado;
import vrp.engine.testsupport.Planes;
import vrp.engine.testsupport.Problemas;

class JsonSupportTest {

    @Test
    void serializaCoordenadasConSusNombresCamelCase() {
        String json = JsonSupport.mapper().valueToTree(Problemas.c(-34.5, -58.5)).toString();
        assertTrue(json.contains("\"lat\":-34.5"));
        assertTrue(json.contains("\"lon\":-58.5"));
    }

    @Test
    void losEnumsViajanEnMinuscula() {
        String json = JsonSupport.mapper().valueToTree(EstadoParada.EN_CAMINO).toString();
        assertEquals("\"en_camino\"", json);
        assertEquals("\"requiere_confirmacion\"", JsonSupport.mapper().valueToTree(EstadoPlan.REQUIERE_CONFIRMACION).toString());
    }

    @Test
    void aceptaEnumsSinImportarMayusculas() throws Exception {
        assertEquals(EstadoParada.EN_CAMINO,
                JsonSupport.mapper().readValue("\"EN_CAMINO\"", EstadoParada.class));
        assertEquals(EstadoParada.EN_CAMINO,
                JsonSupport.mapper().readValue("\"En_Camino\"", EstadoParada.class));
    }

    @Test
    void lasHorasSeEscribenEnIso() {
        assertEquals("\"08:00\"", JsonSupport.mapper().valueToTree(LocalTime.of(8, 0)).toString());
        assertEquals("\"08:00:30\"", JsonSupport.mapper().valueToTree(LocalTime.of(8, 0, 30)).toString());
        assertEquals("\"2026-10-26\"", JsonSupport.mapper().valueToTree(LocalDate.of(2026, 10, 26)).toString());
    }

    @Test
    void lasHorasSeAceptanConYsinSegundosONumeros() throws Exception {
        assertEquals(LocalTime.of(8, 0), JsonSupport.mapper().readValue("\"8:00\"", LocalTime.class));
        assertEquals(LocalTime.of(8, 0), JsonSupport.mapper().readValue("\"08:00\"", LocalTime.class));
        assertEquals(LocalTime.of(8, 30, 15), JsonSupport.mapper().readValue("\"08:30:15\"", LocalTime.class));
        assertNull(JsonSupport.mapper().readValue("\"\"", LocalTime.class));
    }

    @Test
    void unaHoraInvalidaFallaAlDeserializar() {
        assertThrows(Exception.class, () -> JsonSupport.mapper().readValue("\"25:99\"", LocalTime.class));
    }

    @Test
    void losCamposNulosNoSeEscriben() throws Exception {
        Entrega e = new Entrega("E1", null, Problemas.c(-34.6, -58.5), 0, 0, null, 1);
        JsonNode nodo = JsonSupport.mapper().readTree(JsonSupport.mapper().writeValueAsString(e));
        assertFalse(nodo.has("nombre"));
        assertFalse(nodo.has("ventana"));
        assertTrue(nodo.has("id"));
    }

    @Test
    void losCamposDesconocidosSeIgnoran() throws Exception {
        String json = """
                { "id": "E1", "coordenada": { "lat": -34.6, "lon": -58.5 }, "campoRaro": 42 }
                """;
        Entrega e = JsonSupport.mapper().readValue(json, Entrega.class);
        assertEquals("E1", e.id());
    }

    @Test
    void elJsonDeUnDepositoNoIncluyePropiedadesCalculadas() throws Exception {
        Deposito d = new Deposito("D1", "Central", Problemas.c(-34.6, -58.5),
                LocalTime.of(6, 0), LocalTime.of(22, 0), 30);
        JsonNode nodo = JsonSupport.mapper().readTree(JsonSupport.mapper().writeValueAsString(d));
        assertFalse(nodo.has("ventana"), "ventana() es un método derivado, no un campo del contrato");
        assertEquals("06:00", nodo.get("ventanaDesde").asText());
        assertEquals(30, nodo.get("estadiaMin").asInt());
    }

    @Test
    void elJsonDeUnVehiculoNoIncluyePropiedadesCalculadas() throws Exception {
        JsonNode nodo = JsonSupport.mapper().readTree(JsonSupport.mapper().writeValueAsString(Problemas.vehiculo("V1", 10)));
        assertFalse(nodo.has("horaSalidaMasTemprana"));
        assertEquals(1, nodo.get("maxViajes").asInt());
    }

    @Test
    void unProblemaSobreviveIdaYVuelta() throws Exception {
        ProblemaVRP original = Problemas.problema(
                new Deposito("D1", "Central", Problemas.c(-34.6, -58.5), LocalTime.of(6, 0), LocalTime.of(22, 0), 30),
                List.of(new Entrega("E1", "Cliente", Problemas.c(-34.61, -58.51), 3, 10,
                        new VentanaHoraria(LocalTime.of(9, 0), LocalTime.of(12, 30)), 2)),
                new Vehiculo("V1", "Camion", 20, LocalTime.of(8, 0), LocalTime.of(18, 0), "D1", "D1", 2));

        String json = JsonSupport.mapper().writeValueAsString(original);
        ProblemaVRP copia = JsonSupport.mapper().readValue(json, ProblemaVRP.class);
        assertEquals(original, copia);
    }

    @Test
    void losResultadosPolimorficosLlevanSuTipo() throws Exception {
        PlanDeRuteo plan = Planes.plan(Problemas.deposito("D1", -34.6, -58.5), List.of());
        String json = JsonSupport.mapper().writeValueAsString(new PlanGenerado(plan));
        assertTrue(json.contains("\"resultado\" : \"plan_generado\""));
        assertTrue(json.contains("\"plan\""));
    }

    @Test
    void elPlanSobreviveIdaYVuelta() throws Exception {
        PlanDeRuteo plan = Planes.plan(Problemas.deposito("D1", -34.6, -58.5),
                List.of(Planes.ruta(Problemas.vehiculo("V1", 10), Problemas.deposito("D1", -34.6, -58.5),
                        List.of(Problemas.entrega("E1", -34.61, -58.51)))));
        String json = JsonSupport.mapper().writeValueAsString(plan);
        PlanDeRuteo copia = JsonSupport.mapper().readValue(json, PlanDeRuteo.class);
        assertEquals(plan, copia);
    }

    @Test
    void unaCoordenadaSobreviveIdaYVuelta() throws Exception {
        Coordenada original = new Coordenada(12.3456789, -98.7654321);
        Coordenada copia = JsonSupport.mapper().readValue(
                JsonSupport.mapper().writeValueAsString(original), Coordenada.class);
        assertEquals(original, copia);
    }

    @Test
    void requisitosYHabilitacionesVanYVuelvenYSonOpcionales() throws Exception {
        var mapper = JsonSupport.mapper();
        vrp.engine.model.Entrega e = new vrp.engine.model.Entrega("E1", "E1", Problemas.c(-34.6, -58.5), 1, 5,
                null, 1, java.util.Set.of("CONGELADO"));
        assertEquals(e, mapper.readValue(mapper.writeValueAsString(e), vrp.engine.model.Entrega.class));

        vrp.engine.model.Entrega sinCampo = mapper.readValue(
                "{\"id\":\"E2\",\"coordenada\":{\"lat\":-34.6,\"lon\":-58.5},\"demanda\":1}",
                vrp.engine.model.Entrega.class);
        assertTrue(sinCampo.requisitos().isEmpty());

        vrp.engine.model.Vehiculo v = mapper.readValue(
                "{\"id\":\"V1\",\"capacidad\":5,\"horaSalida\":\"08:00\",\"habilitaciones\":[\"frio\"]}",
                vrp.engine.model.Vehiculo.class);
        assertEquals(java.util.Set.of("FRIO"), v.habilitaciones());
    }

}
