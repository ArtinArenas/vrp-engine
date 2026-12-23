package vrp.engine.routing;

/**
 * De dónde salieron los tiempos y distancias de un plan. Con esto se puede comparar lo estimado
 * contra lo real de cada proveedor.
 *
 * @param proveedor     nombre del proveedor (valhalla, osrm)
 * @param multiplicador factor que se aplicó a sus tiempos (1 = sin corregir)
 * @param pares         cantidad de pares origen-destino que aportó
 */
public record FuenteTiempos(String proveedor, double multiplicador, long pares) {
}
