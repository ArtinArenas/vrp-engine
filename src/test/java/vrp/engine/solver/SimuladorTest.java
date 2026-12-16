package vrp.engine.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import vrp.engine.model.Deposito;
import vrp.engine.model.Entrega;
import vrp.engine.model.ProblemaVRP;
import vrp.engine.model.VentanaHoraria;
import vrp.engine.routing.MatrizRuteo;
import vrp.engine.testsupport.Problemas;

class SimuladorTest {

    private static final Deposito D1 = new Deposito("D1", "Central", Problemas.c(-34.60, -58.50),
            LocalTime.MIN, LocalTime.MAX, 0);
    private static final long OCHO = 8 * 3600;

    /** Modelo con D1, E1 y E2 (en ese orden de nodos). */
    private static ModeloRuteo modelo(VentanaHoraria ventanaE1) {
        Entrega e1 = new Entrega("E1", "Uno", Problemas.c(-34.61, -58.51), 1, 5, ventanaE1, 1);
        Entrega e2 = new Entrega("E2", "Dos", Problemas.c(-34.62, -58.52), 1, 5, null, 1);
        ProblemaVRP problema = new ProblemaVRP(LocalDate.of(2026, 10, 26), List.of(D1),
                List.of(e1, e2), List.of(Problemas.vehiculo("V1", 10)));
        return ModeloBuilder.construir(problema, Map.of(), null, ParametrosSolver.porDefecto());
    }

    /** D1->E1: 10 min, E1->E2: 15 min, E2->D1: 5 min. */
    private static MatrizRuteo matriz() {
        double[][] d = new double[3][3];
        long[][] t = new long[3][3];
        d[0][1] = 1_000;
        t[0][1] = 600;
        d[1][2] = 2_000;
        t[1][2] = 900;
        d[2][0] = 1_500;
        t[2][0] = 300;
        return new MatrizRuteo(d, t);
    }

    @Test
    void calculaIniciosDeServicioSinEspera() {
        Simulador.Resultado r = Simulador.simular(modelo(null), matriz(), 0, List.of(1, 2));

        assertEquals(2, r.pasos().size());
        assertEquals(OCHO + 600, r.pasos().get(0).inicioServicioSeg(), "8:10");
        assertEquals(600, r.pasos().get(0).duracionSeg());
        assertEquals(1_000, r.pasos().get(0).distanciaM());
        assertEquals(OCHO + 600 + 300 + 900, r.pasos().get(1).inicioServicioSeg(), "8:30");
        assertEquals(900, r.pasos().get(1).duracionSeg());
        assertEquals(2_000, r.pasos().get(1).distanciaM());
    }

    @Test
    void elRegresoSumaElUltimoTramo() {
        Simulador.Resultado r = Simulador.simular(modelo(null), matriz(), 0, List.of(1, 2));

        // 8:00 + 10 + 5 + 15 + 5 + 5 = 8:40
        assertEquals(OCHO + 600 + 300 + 900 + 300 + 300, r.regresoSeg());
        assertEquals(300, r.duracionRegresoSeg());
        assertEquals(1_500, r.distanciaRegresoM());
    }

    @Test
    void losTotalesIncluyenElRegreso() {
        Simulador.Resultado r = Simulador.simular(modelo(null), matriz(), 0, List.of(1, 2));

        assertEquals(4_500, r.distanciaTotalM());
        assertEquals(2_400, r.duracionTotalSeg());
    }

    @Test
    void siElPrimerClienteAbreMasTardeLaSalidaSeDemora() {
        VentanaHoraria desdeLasNueve = new VentanaHoraria(LocalTime.of(9, 0), LocalTime.of(12, 0));

        Simulador.Resultado r = Simulador.simular(modelo(desdeLasNueve), matriz(), 0, List.of(1, 2));

        assertEquals(9 * 3600 - 600, r.salidaSeg(), "sale 8:50 para llegar justo a las 9:00");
        assertEquals(9 * 3600, r.pasos().get(0).inicioServicioSeg());
        assertEquals(600, r.pasos().get(0).duracionSeg(), "sin espera en la puerta");
        assertEquals(9 * 3600 + 300 + 900, r.pasos().get(1).inicioServicioSeg(), "9:20");
        assertEquals(9 * 3600 + 300 + 900 + 300 + 300, r.regresoSeg(), "9:30");
        assertEquals(r.regresoSeg() - r.salidaSeg(), r.duracionTotalSeg(), "40 min, no 1 h 30");
    }

    @Test
    void laSalidaNoSeAdelantaSiElPrimerClienteYaEstaAbierto() {
        Simulador.Resultado r = Simulador.simular(modelo(null), matriz(), 0, List.of(1, 2));

        assertEquals(OCHO, r.salidaSeg());
    }

    @Test
    void laEsperaEnUnaParadaIntermediaSeIncluyeEnLaDuracionDelTramo() {
        VentanaHoraria desdeLasNueve = new VentanaHoraria(LocalTime.of(9, 0), LocalTime.of(12, 0));

        // E1 abre a las 9; se visita segunda, despues de E2 (sin ventana).
        Simulador.Resultado r = Simulador.simular(modelo(desdeLasNueve), matriz(), 0, List.of(2, 1));

        assertEquals(OCHO, r.salidaSeg(), "E2 esta abierta: sale a horario");
        assertEquals(9 * 3600, r.pasos().get(1).inicioServicioSeg(), "espera a que abra E1");
        assertEquals(9 * 3600 - (OCHO + r.pasos().get(0).duracionSeg() + 300),
                r.pasos().get(1).duracionSeg(), "el tramo incluye viaje y espera");
    }

    @Test
    void unaRutaVaciaSoloVaDelInicioAlFin() {
        Simulador.Resultado r = Simulador.simular(modelo(null), matriz(), 0, List.of());

        assertTrue(r.pasos().isEmpty());
        assertEquals(OCHO, r.regresoSeg());
        assertEquals(0, r.duracionTotalSeg());
        assertEquals(0, r.distanciaTotalM());
    }
}
