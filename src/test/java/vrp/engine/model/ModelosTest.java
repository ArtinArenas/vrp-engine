package vrp.engine.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import vrp.engine.testsupport.Problemas;

class ModelosTest {

    private static final Coordenada C = Problemas.c(-34.64, -58.59);

    @Test
    void unaEntregaSinCoordenadaNoSePuedeConstruir() {
        assertThrows(IllegalArgumentException.class,
                () -> new Entrega("E1", "Cliente", null, 1, 0, null, 1));
    }

    @Test
    void laPrioridadInvalidaCaeAUno() {
        assertEquals(1, new Entrega("E1", null, C, 0, 0, null, 0).prioridad());
        assertEquals(1, new Entrega("E1", null, C, 0, 0, null, -5).prioridad());
        assertEquals(3, new Entrega("E1", null, C, 0, 0, null, 3).prioridad());
    }

    @Test
    void unaEntregaConservaSusDatos() {
        VentanaHoraria ventana = new VentanaHoraria(LocalTime.of(9, 0), LocalTime.of(12, 0));
        Entrega e = new Entrega("E1", "Cliente", C, 4, 10, ventana, 2);
        assertEquals("E1", e.id());
        assertEquals("Cliente", e.nombre());
        assertSame(C, e.coordenada());
        assertEquals(4, e.demanda());
        assertEquals(10, e.servicioMin());
        assertSame(ventana, e.ventana());
        assertEquals(2, e.prioridad());
    }

    @Test
    void laCopiaConOtraCoordenadaConservaElResto() {
        Entrega original = new Entrega("E1", "Cliente", C, 4, 10, null, 2);
        Coordenada nueva = Problemas.c(-34.0, -58.0);
        Entrega copia = original.conCoordenada(nueva);
        assertSame(nueva, copia.coordenada());
        assertEquals(original.id(), copia.id());
        assertEquals(original.demanda(), copia.demanda());
        assertEquals(original.prioridad(), copia.prioridad());
    }

    @Test
    void elDepositoCompletaSusValoresPorDefecto() {
        Deposito d = new Deposito("D1", null, C, null, null, -10);
        assertEquals(LocalTime.MIN, d.ventanaDesde());
        assertEquals(LocalTime.MAX, d.ventanaHasta());
        assertEquals(0, d.estadiaMin());
        assertEquals(LocalTime.MIN, d.ventana().desde());
    }

    @Test
    void unDepositoSinCoordenadaNoSePuedeConstruir() {
        assertThrows(IllegalArgumentException.class,
                () -> new Deposito("D1", "Central", null, null, null, 0));
    }

    @Test
    void elVehiculoNormalizaSusValores() {
        Vehiculo v = new Vehiculo("V1", null, 10, LocalTime.of(8, 0), null, null, null, 0);
        assertEquals(1, v.maxViajes());
        assertEquals(LocalTime.of(8, 0), v.horaSalidaMasTemprana());
    }

    @Test
    void elProblemaNormalizaListasNulas() {
        ProblemaVRP p = new ProblemaVRP(null, null, null, null);
        assertTrue(p.depositos().isEmpty());
        assertTrue(p.entregas().isEmpty());
        assertTrue(p.vehiculos().isEmpty());
        assertTrue(p.geocodificado(), "sin depositos ni entregas no falta ninguna coordenada");
    }

    @Test
    void elProblemaEncuentraDepositos() {
        Deposito d1 = Problemas.deposito("D1", -34.6, -58.5);
        Deposito d2 = Problemas.deposito("D2", -34.7, -58.6);
        Vehiculo sinDepositos = Problemas.vehiculo("V1", 10);
        Vehiculo conSalida = new Vehiculo("V2", null, 10, LocalTime.of(8, 0), null, "D2", null, 1);
        Vehiculo conLlegada = new Vehiculo("V3", null, 10, LocalTime.of(8, 0), null, "D1", "D2", 1);
        ProblemaVRP p = new ProblemaVRP(LocalDate.of(2026, 10, 26), List.of(d1, d2), List.of(),
                List.of(sinDepositos, conSalida, conLlegada));

        assertSame(d2, p.deposito("D2"));
        assertNull(p.deposito("NO-EXISTE"));
        assertSame(d1, p.depositoSalida(sinDepositos));
        assertSame(d2, p.depositoSalida(conSalida));
        assertSame(d2, p.depositoLlegada(conLlegada), "declara D2 como deposito de llegada");
        assertSame(d2, p.depositoLlegada(conSalida), "sin deposito de llegada vuelve al de salida");
    }

    @Test
    void elProblemaEstaGeocodificadoSiTodosTienenCoordenadas() {
        ProblemaVRP p = Problemas.problema(Problemas.deposito("D1", -34.6, -58.5),
                List.of(Problemas.entrega("E1", -34.61, -58.51)), Problemas.vehiculo("V1", 10));
        assertTrue(p.geocodificado());
        assertEquals(2, p.depositos().size() + p.entregas().size());
    }

    @Test
    void losEstadosCerradosSonDefinitivos() {
        assertTrue(EstadoParada.ENTREGADO.cerrado());
        assertTrue(EstadoParada.CANCELADO.cerrado());
        assertTrue(EstadoParada.DEVOLVER_A_DEPOSITO.cerrado());
        assertFalse(EstadoParada.PENDIENTE.cerrado());
        assertFalse(EstadoParada.EN_CAMINO.cerrado());
        assertFalse(EstadoParada.REPROGRAMADO.cerrado());
    }

    @Test
    void elContextoNormalizaListasNulas() {
        ContextoOperativo contexto = new ContextoOperativo(LocalDate.of(2026, 10, 26), null, null);
        assertTrue(contexto.depositos().isEmpty());
        assertTrue(contexto.vehiculos().isEmpty());
    }

    @Test
    void lasEtiquetasSeNormalizanYNuloEsNinguna() {
        Entrega e = new Entrega("E1", "E1", Problemas.c(-34.6, -58.5), 1, 5, null, 1,
                new java.util.HashSet<>(java.util.Arrays.asList(" congelado ", "", null, "CONGELADO", "frio")));
        assertEquals(java.util.List.of("CONGELADO", "FRIO"), java.util.List.copyOf(e.requisitos()));
        assertTrue(new Entrega("E2", "E2", Problemas.c(-34.6, -58.5), 1, 5, null, 1, null).requisitos().isEmpty());
        assertTrue(Problemas.entrega("E3", -34.6, -58.5).requisitos().isEmpty());
        assertTrue(Problemas.vehiculo("V1", 10).habilitaciones().isEmpty());
        assertEquals(java.util.Set.of("FRIO", "SECO"), vrp.engine.model.Etiquetas.desdeTexto("frio; seco | frio,"));
    }

    @Test
    void unVehiculoLlevaLaEntregaSiCumpleTodosSusRequisitos() {
        Entrega congelada = new Entrega("E1", "E1", Problemas.c(-34.6, -58.5), 1, 5, null, 1,
                java.util.Set.of("CONGELADO"));
        Vehiculo frio = new Vehiculo("V1", "V1", 10, java.time.LocalTime.of(8, 0), java.time.LocalTime.of(18, 0),
                null, null, 1, java.util.Set.of("congelado", "refrigerado"));
        assertTrue(frio.puedeLlevar(congelada));
        assertTrue(frio.puedeLlevar(Problemas.entrega("E2", -34.6, -58.5)));
        assertFalse(Problemas.vehiculo("V2", 10).puedeLlevar(congelada));
        assertEquals(frio.habilitaciones(), frio.con("D2", 3).habilitaciones());
        assertEquals(congelada.requisitos(), congelada.conCoordenada(Problemas.c(-34.7, -58.6)).requisitos());
    }
}
