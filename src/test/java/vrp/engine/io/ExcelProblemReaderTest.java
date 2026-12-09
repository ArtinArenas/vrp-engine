package vrp.engine.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vrp.engine.model.ContextoOperativo;
import vrp.engine.model.Entrega;
import vrp.engine.testsupport.Problemas;

class ExcelProblemReaderTest {

    @TempDir
    Path temp;

    private static ContextoOperativo contexto() {
        return new ContextoOperativo(LocalDate.of(2026, 10, 26),
                List.of(Problemas.deposito("D1", -34.6, -58.5)),
                List.of(Problemas.vehiculo("V1", 20)));
    }

    private Path libro(String nombre, boolean conFilaVacia) throws IOException {
        Path archivo = temp.resolve(nombre);
        try (Workbook libro = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(archivo)) {
            Sheet hoja = libro.createSheet("Entregas");
            Row cabecera = hoja.createRow(0);
            String[] columnas = {"id", "nombre", "lat", "lon", "demanda", "servicio_min"};
            for (int i = 0; i < columnas.length; i++) cabecera.createCell(i).setCellValue(columnas[i]);

            Row fila1 = hoja.createRow(1);
            fila1.createCell(0).setCellValue("E1");
            fila1.createCell(1).setCellValue("Juan Perez");
            fila1.createCell(2).setCellValue(-34.6412);
            fila1.createCell(3).setCellValue(-58.5923);
            fila1.createCell(4).setCellValue(2);
            fila1.createCell(5).setCellValue(10);

            if (conFilaVacia) hoja.createRow(2);

            Row fila3 = hoja.createRow(conFilaVacia ? 3 : 2);
            fila3.createCell(0).setCellValue("E2");
            fila3.createCell(2).setCellValue(-34.6521);
            fila3.createCell(3).setCellValue(-58.5812);

            libro.write(out);
        }
        return archivo;
    }

    @Test
    void leeLaPrimeraHojaConEncabezados() throws IOException {
        ResultadoLectura lectura = new ExcelProblemReader().leer(libro("clientes.xlsx", false), contexto());

        assertTrue(lectura.valido(), () -> "errores: " + lectura.errores());
        assertEquals(2, lectura.problema().entregas().size());
        Entrega e1 = lectura.problema().entregas().get(0);
        assertEquals("E1", e1.id());
        assertEquals("Juan Perez", e1.nombre());
        assertEquals(2, e1.demanda());
        assertEquals(10, e1.servicioMin());
        assertEquals(-34.6412, e1.coordenada().lat(), 1e-9);
        assertEquals(0, lectura.problema().entregas().get(1).demanda(), "celda vacía = 0");
    }

    @Test
    void saltaLasFilasVacias() throws IOException {
        ResultadoLectura lectura = new ExcelProblemReader().leer(libro("con-hueco.xlsx", true), contexto());
        assertTrue(lectura.valido(), () -> "errores: " + lectura.errores());
        assertEquals(2, lectura.problema().entregas().size());
        assertEquals("E2", lectura.problema().entregas().get(1).id());
    }

    @Test
    void sinContextoNoSePuedeLeer() throws IOException {
        ResultadoLectura lectura = new ExcelProblemReader().leer(libro("sin-contexto.xlsx", false), null);
        assertNull(lectura.problema());
        assertTrue(lectura.errores().get(0).mensaje().contains("contexto operativo"));
    }

    @Test
    void unLibroSinDatosDevuelveUnProblemaSinEntregas() throws IOException {
        Path archivo = temp.resolve("vacio.xlsx");
        try (Workbook libro = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(archivo)) {
            Sheet hoja = libro.createSheet("Hoja1");
            Row cabecera = hoja.createRow(0);
            cabecera.createCell(0).setCellValue("id");
            libro.write(out);
        }
        ResultadoLectura lectura = new ExcelProblemReader().leer(archivo, contexto());
        assertTrue(lectura.valido(), () -> "errores: " + lectura.errores());
        assertTrue(lectura.problema().entregas().isEmpty());
    }

    @Test
    void reconoceLasExtensionesDeExcel() {
        ExcelProblemReader lector = new ExcelProblemReader();
        assertTrue(lector.soporta(Path.of("a.xls")));
        assertTrue(lector.soporta(Path.of("a.XLSX")));
        assertFalse(lector.soporta(Path.of("a.csv")));
    }
}
