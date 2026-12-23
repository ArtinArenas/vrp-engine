package vrp.engine.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vrp.engine.solver.Objetivo;
import vrp.engine.solver.ParametrosSolver;

class ConfiguracionMotorTest {

    @TempDir
    Path temp;

    @Test
    void losValoresPorDefectoSonSeguros() {
        ConfiguracionMotor cfg = ConfiguracionMotor.desdeProperties(new Properties());

        assertNull(cfg.valhallaUrl());
        assertNull(cfg.osrmUrl());
        assertEquals("auto", cfg.valhallaCosting());
        assertEquals(50, cfg.tamanoBloqueMatriz());
        assertEquals(30, cfg.timeoutHttpSeg());
        assertEquals(Objetivo.DISTANCIA, cfg.objetivo());
        assertEquals(40, cfg.tiempoLimiteSolverSeg());
        assertEquals(10_000_000L, cfg.penalizacionBase());
        assertEquals(0L, cfg.coeficienteBalanceo());
        assertTrue(cfg.permitirPuntosDesconectados());
    }

    @Test
    void leeTodosLosValoresDesdeProperties() {
        Properties p = new Properties();
        p.setProperty("Valhalla.url", "http://valhalla:8002");
        p.setProperty("OSRM.url", "http://osrm:5000");
        p.setProperty("Valhalla.costing", "truck");
        p.setProperty("Matriz.tamanoBloque", "100");
        p.setProperty("Http.timeoutSeg", "45");
        p.setProperty("Solver.objetivo", "tiempo");
        p.setProperty("Solver.tiempoLimiteSeg", "25");
        p.setProperty("Solver.penalizacionBase", "123456");
        p.setProperty("Solver.coeficienteBalanceo", "7");
        p.setProperty("Solver.permitirPuntosDesconectados", "false");

        ConfiguracionMotor cfg = ConfiguracionMotor.desdeProperties(p);

        assertEquals("http://valhalla:8002", cfg.valhallaUrl());
        assertEquals("http://osrm:5000", cfg.osrmUrl());
        assertEquals("truck", cfg.valhallaCosting());
        assertEquals(100, cfg.tamanoBloqueMatriz());
        assertEquals(45, cfg.timeoutHttpSeg());
        assertEquals(Objetivo.TIEMPO, cfg.objetivo());
        assertEquals(25, cfg.tiempoLimiteSolverSeg());
        assertEquals(123_456L, cfg.penalizacionBase());
        assertEquals(7L, cfg.coeficienteBalanceo());
        assertFalse(cfg.permitirPuntosDesconectados());
    }

    @Test
    void losParametrosDelSolverReflejanLaConfiguracion() {
        Properties p = new Properties();
        p.setProperty("Solver.objetivo", "TIEMPO");
        p.setProperty("Solver.tiempoLimiteSeg", "3");
        p.setProperty("Solver.penalizacionBase", "999");
        p.setProperty("Solver.coeficienteBalanceo", "4");
        p.setProperty("Solver.permitirPuntosDesconectados", "false");

        ParametrosSolver parametros = ConfiguracionMotor.desdeProperties(p).parametrosSolver();

        assertEquals(Objetivo.TIEMPO, parametros.objetivo());
        assertEquals(3, parametros.tiempoLimiteSeg());
        assertEquals(999L, parametros.penalizacionBase());
        assertEquals(4L, parametros.coeficienteBalanceo());
        assertFalse(parametros.permitirPuntosDesconectados());
    }

    @Test
    void losEspaciosAlrededorDeLosValoresSeIgnoran() {
        Properties p = new Properties();
        p.setProperty("Valhalla.url", "  http://valhalla:8002  ");
        p.setProperty("Solver.objetivo", " tiempo ");
        p.setProperty("Solver.tiempoLimiteSeg", " 5 ");
        p.setProperty("Solver.permitirPuntosDesconectados", " false ");

        ConfiguracionMotor cfg = ConfiguracionMotor.desdeProperties(p);

        assertEquals("http://valhalla:8002", cfg.valhallaUrl());
        assertEquals(Objetivo.TIEMPO, cfg.objetivo());
        assertEquals(5, cfg.tiempoLimiteSolverSeg());
        assertFalse(cfg.permitirPuntosDesconectados());
    }

    @Test
    void lasPropiedadesVaciasCaenAlValorPorDefecto() {
        Properties p = new Properties();
        p.setProperty("Valhalla.url", "   ");
        p.setProperty("Solver.tiempoLimiteSeg", "");

        ConfiguracionMotor cfg = ConfiguracionMotor.desdeProperties(p);

        assertNull(cfg.valhallaUrl());
        assertEquals(40, cfg.tiempoLimiteSolverSeg());
    }

    @Test
    void porDefectoValhallaVaPrimeroYNoSeCorrigenLosTiempos() {
        ConfiguracionMotor cfg = ConfiguracionMotor.desdeProperties(new Properties());

        assertEquals(java.util.List.of("valhalla", "osrm"), cfg.ordenProveedores());
        assertEquals(1.0, cfg.multiplicadorValhalla());
        assertEquals(1.0, cfg.multiplicadorOsrm());
    }

    @Test
    void elOrdenYLosMultiplicadoresSeConfiguran() {
        Properties p = new Properties();
        p.setProperty("Ruteo.orden", " OSRM , valhalla");
        p.setProperty("OSRM.multiplicadorTiempo", "1.7");
        p.setProperty("Matriz.pedidosSimultaneos", "2");

        ConfiguracionMotor cfg = ConfiguracionMotor.desdeProperties(p);

        assertEquals(java.util.List.of("osrm", "valhalla"), cfg.ordenProveedores());
        assertEquals(1.7, cfg.multiplicadorOsrm());
        assertEquals(2, cfg.pedidosSimultaneos());
    }

    @Test
    void unProveedorDesconocidoOUnMultiplicadorInvalidoFallan() {
        Properties orden = new Properties();
        orden.setProperty("Ruteo.orden", "google");
        assertThrows(IllegalArgumentException.class, () -> ConfiguracionMotor.desdeProperties(orden));
        Properties cero = new Properties();
        cero.setProperty("Valhalla.multiplicadorTiempo", "0");
        assertThrows(IllegalArgumentException.class, () -> ConfiguracionMotor.desdeProperties(cero));
    }

    @Test
    void leeDesdeUnArchivoProperties() throws IOException {
        Path archivo = temp.resolve("vrp.properties");
        Files.writeString(archivo, """
                Valhalla.url=http://valhalla:8002
                Solver.objetivo=DISTANCIA
                Solver.tiempoLimiteSeg=15
                Solver.permitirPuntosDesconectados=true
                """);

        ConfiguracionMotor cfg = ConfiguracionMotor.desdeArchivo(archivo);

        assertEquals("http://valhalla:8002", cfg.valhallaUrl());
        assertEquals(15, cfg.tiempoLimiteSolverSeg());
        assertTrue(cfg.permitirPuntosDesconectados());
    }

    @Test
    void unObjetivoDesconocidoFalla() {
        Properties p = new Properties();
        p.setProperty("Solver.objetivo", "PRECIO");
        assertThrows(IllegalArgumentException.class, () -> ConfiguracionMotor.desdeProperties(p));
    }

    @Test
    void unNumeroInvalidoFalla() {
        Properties p = new Properties();
        p.setProperty("Solver.tiempoLimiteSeg", "diez");
        assertThrows(NumberFormatException.class, () -> ConfiguracionMotor.desdeProperties(p));
    }
}
