package vrp.engine.plan;

public enum MotivoOmision {
    CAPACIDAD_INDIVIDUAL,
    VENTANA_HORARIA_IMPOSIBLE,
    RESTRICCIONES_COMBINADAS,
    SIN_SOLUCION,
    SIN_RUTA,
    SIN_VEHICULO_COMPATIBLE,
    /** Habia lugar en alguna ruta: la busqueda termino antes de ubicarla. */
    TIEMPO_INSUFICIENTE
}
