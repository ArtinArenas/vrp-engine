package vrp.engine.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vrp.engine.model.ContextoOperativo;
import vrp.engine.model.Entrega;
import vrp.engine.model.ProblemaVRP;
import vrp.engine.model.VentanaHoraria;
import vrp.engine.testsupport.Problemas;

class CsvProblemReaderTest {

    @TempDir
    Path temp;

    private static ContextoOperativo contexto() {
        return new ContextoOperativo(LocalDate.of(2026, 10, 26),
                List.of(Problemas.deposito("D1", -34.6, -58.5)),
                List.of(Problemas.vehiculo("V1", 20)));
    }

    private Path escribir(String nombre, String contenido) throws IOException {
        Path archivo = temp.resolve(nombre);
        Files.writeString(archivo, contenido, StandardCharsets.UTF_8);
        return archivo;
    }

    @Test
    void leeUnCsvConPuntoYComa() throws IOException {
        Path archivo = escribir("clientes.csv", """
                id;nombre;lat;lon;demanda;servicio_min;ventana_desde;ventana_hasta;prioridad
                E1;Juan Perez;-34.6412;-58.5923;2;10;09:00;12:00;3
                E2;Ana Gomez;-34.6521;-58.5812;1;5;;;1
                """);

        ResultadoLectura lectura = new CsvProblemReader().leer(archivo, contexto());

        assertTrue(lectura.valido(), () -> "errores: " + lectura.errores());
        ProblemaVRP p = lectura.problema();
        assertEquals(LocalDate.of(2026, 10, 26), p.fecha());
        assertEquals(1, p.depositos().size());
        assertEquals(1, p.vehiculos().size());
        assertEquals(2, p.entregas().size());
        Entrega e1 = p.entregas().get(0);
        assertEquals("E1", e1.id());
        assertEquals("Juan Perez", e1.nombre());
        assertEquals(2, e1.demanda());
        assertEquals(10, e1.servicioMin());
        assertEquals(3, e1.prioridad());
        assertEquals(new VentanaHoraria(LocalTime.of(9, 0), LocalTime.of(12, 0)), e1.ventana());
        assertNull(p.entregas().get(1).ventana());
    }

    @Test
    void leeUnCsvConComa() throws IOException {
        Path archivo = escribir("clientes-coma.csv", """
                id,nombre,lat,lon,demanda
                E1,Juan Perez,-34.6412,-58.5923,2
                """);
        ResultadoLectura lectura = new CsvProblemReader().leer(archivo, contexto());
        assertTrue(lectura.valido(), () -> "errores: " + lectura.errores());
        assertEquals(1, lectura.problema().entregas().size());
    }

    @Test
    void ignoraElBomDeExcel() throws IOException {
        Path archivo = escribir("bom.csv", "\uFEFFid;lat;lon\nE1;-34.6;-58.5\n");
        ResultadoLectura lectura = new CsvProblemReader().leer(archivo, contexto());
        assertTrue(lectura.valido(), () -> "errores: " + lectura.errores());
        assertEquals("E1", lectura.problema().entregas().get(0).id());
    }

    @Test
    void aceptaEncabezadosConMayusculasTildesYGuiones() throws IOException {
        Path archivo = escribir("alias.csv", """
                ID;Cliente;Latitud;Longitud;Carga;Tiempo de Servicio;Ventana Desde;Ventana Hasta
                E1;Juan;-34.6;-58.5;4;7;8:00;9:30
                """);
        ResultadoLectura lectura = new CsvProblemReader().leer(archivo, contexto());
        assertTrue(lectura.valido(), () -> "errores: " + lectura.errores());
        Entrega e = lectura.problema().entregas().get(0);
        assertEquals("Juan", e.nombre());
        assertEquals(4, e.demanda());
        assertEquals(7, e.servicioMin());
        assertEquals(LocalTime.of(8, 0), e.ventana().desde());
        assertEquals(LocalTime.of(9, 30), e.ventana().hasta());
    }

    @Test
    void sinIdGeneraUnoSegunLaFila() throws IOException {
        Path archivo = escribir("sin-id.csv", """
                lat;lon
                -34.6;-58.5
                -34.61;-58.51
                """);
        ResultadoLectura lectura = new CsvProblemReader().leer(archivo, contexto());
        assertEquals("E1", lectura.problema().entregas().get(0).id());
        assertEquals("E2", lectura.problema().entregas().get(1).id());
    }

    @Test
    void sinContextoNoSePuedeLeer() throws IOException {
        Path archivo = escribir("sin-contexto.csv", "lat;lon\n-34.6;-58.5\n");
        ResultadoLectura lectura = new CsvProblemReader().leer(archivo, null);
        assertNull(lectura.problema());
        assertTrue(lectura.errores().get(0).mensaje().contains("contexto operativo"));
    }

    @Test
    void unaFilaSinCoordenadasEsUnErrorYNoCortaLaLectura() throws IOException {
        Path archivo = escribir("sin-coords.csv", """
                id;lat;lon
                E1;;-58.5
                E2;-34.61;-58.51
                """);
        ResultadoLectura lectura = new CsvProblemReader().leer(archivo, contexto());
        assertFalse(lectura.valido());
        assertEquals(1, lectura.errores().size());
        assertEquals("E1", lectura.errores().get(0).referencia());
        assertTrue(lectura.errores().get(0).mensaje().contains("Faltan latitud"));
        assertEquals(1, lectura.problema().entregas().size(), "la fila válida se conserva");
    }

    @Test
    void unaFilaConNumeroInvalidoEsUnError() throws IOException {
        Path archivo = escribir("numero-roto.csv", """
                id;lat;lon;demanda
                E1;-34.6;-58.5;mucho
                """);
        ResultadoLectura lectura = new CsvProblemReader().leer(archivo, contexto());
        assertFalse(lectura.valido());
        assertTrue(lectura.errores().get(0).mensaje().contains("Fila invalida"));
    }

    @Test
    void unaFilaConHoraInvalidaEsUnError() throws IOException {
        Path archivo = escribir("hora-rota.csv", """
                id;lat;lon;desde;hasta
                E1;-34.6;-58.5;25:00;26:00
                """);
        ResultadoLectura lectura = new CsvProblemReader().leer(archivo, contexto());
        assertFalse(lectura.valido());
        assertTrue(lectura.errores().get(0).mensaje().contains("Fila invalida"));
    }

    @Test
    void losIdsDuplicadosSeInformanJuntoConLasFilas() throws IOException {
        Path archivo = escribir("duplicados.csv", """
                id;lat;lon
                E1;-34.6;-58.5
                E1;-34.61;-58.51
                """);
        ResultadoLectura lectura = new CsvProblemReader().leer(archivo, contexto());
        assertTrue(lectura.errores().stream().anyMatch(e -> e.mensaje().contains("Id duplicado")));
    }

    @Test
    void unCsvVacioDevuelveUnProblemaSinEntregas() throws IOException {
        Path archivo = escribir("vacio.csv", "id;lat;lon\n");
        ResultadoLectura lectura = new CsvProblemReader().leer(archivo, contexto());
        assertTrue(lectura.valido());
        assertTrue(lectura.problema().entregas().isEmpty());
    }

    @Test
    void aceptaComaDecimalEnCoordenadas() throws IOException {
        Path archivo = escribir("coma-decimal.csv", """
                id;lat;lon
                E1;-34,6412;-58,5923
                """);
        ResultadoLectura lectura = new CsvProblemReader().leer(archivo, contexto());
        assertTrue(lectura.valido(), () -> "errores: " + lectura.errores());
        assertEquals(-34.6412, lectura.problema().entregas().get(0).coordenada().lat(), 1e-9);
    }

    @Test
    void reconoceLaExtension() {
        assertTrue(new CsvProblemReader().soporta(Path.of("a.CSV")));
        assertFalse(new CsvProblemReader().soporta(Path.of("a.json")));
    }

    @Test
    void leeLosRequisitosDeLaEntregaSiHayColumna() throws IOException {
        Path archivo = escribir("requisitos.csv", """
                id;lat;lon;requisitos
                E1;-34.6;-58.5;congelado, hidrogrua
                E2;-34.7;-58.6;
                """);
        ResultadoLectura lectura = new CsvProblemReader().leer(archivo, contexto());
        assertTrue(lectura.valido(), () -> "errores: " + lectura.errores());
        assertEquals(java.util.Set.of("CONGELADO", "HIDROGRUA"), lectura.problema().entregas().get(0).requisitos());
        assertTrue(lectura.problema().entregas().get(1).requisitos().isEmpty());
    }

    @Test
    void leeLasClasesDeCargaDeLaEntregaSiHayColumna() throws IOException {
        Path archivo = escribir("clases.csv", """
                id;lat;lon;clases
                E1;-34.6;-58.5;alimento|lacteos
                E2;-34.7;-58.6;
                """);
        ResultadoLectura lectura = new CsvProblemReader().leer(archivo, contexto());
        assertTrue(lectura.valido(), () -> "errores: " + lectura.errores());
        assertEquals(java.util.Set.of("ALIMENTO", "LACTEOS"), lectura.problema().entregas().get(0).clases());
        assertTrue(lectura.problema().entregas().get(1).clases().isEmpty());
    }

    @Test
    void leePesoYVolumenSinConfundirLosConLaDemanda() throws IOException {
        Path archivo = escribir("peso.csv", """
                id;lat;lon;peso;peso_kg;volumen_m3
                E1;-34.6;-58.5;3;120,5;0.75
                E2;-34.7;-58.6;1;;
                """);
        ResultadoLectura lectura = new CsvProblemReader().leer(archivo, contexto());
        assertTrue(lectura.valido(), () -> "errores: " + lectura.errores());
        var e1 = lectura.problema().entregas().get(0);
        // "peso" sola sigue siendo la demanda, como en los archivos de antes.
        assertEquals(3, e1.demanda());
        assertEquals(120.5, e1.pesoKg());
        assertEquals(0.75, e1.volumenM3());
        assertEquals(0.0, lectura.problema().entregas().get(1).pesoKg());
    }
}
