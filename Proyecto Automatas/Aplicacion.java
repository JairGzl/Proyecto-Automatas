import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class Aplicacion {

    private static final Map<Character, Integer> SIMBOLOS_SIMPLES = new HashMap<>();
    static {
        SIMBOLOS_SIMPLES.put(';', Tokens.PYCOMA);
        SIMBOLOS_SIMPLES.put('[', Tokens.CORCHETE_ABRE);
        SIMBOLOS_SIMPLES.put(']', Tokens.CORCHETE_CIERRA);
        SIMBOLOS_SIMPLES.put(',', Tokens.COMA);
        SIMBOLOS_SIMPLES.put(':', Tokens.DOSPUNTOS);
        SIMBOLOS_SIMPLES.put('(', Tokens.PARENTESIS_ABRE);
        SIMBOLOS_SIMPLES.put(')', Tokens.PARENTESIS_CIERRA);
        SIMBOLOS_SIMPLES.put('{', Tokens.LLAVE_ABRE);
        SIMBOLOS_SIMPLES.put('}', Tokens.LLAVE_CIERRA);
        SIMBOLOS_SIMPLES.put('*', Tokens.MULTIPLICA);
        SIMBOLOS_SIMPLES.put('%', Tokens.PORCENTAJE);
        SIMBOLOS_SIMPLES.put('/', Tokens.DIVIDE); // ojo: "//" (comentario) se revisa ANTES que esto
    }

    private static final BigInteger ENTERO_MIN = BigInteger.valueOf(-32768);
    private static final BigInteger ENTERO_MAX = BigInteger.valueOf(32767);

    private final Automata automata;
    private final MatrizTransicion matriz;
    private final TablaTokens tabla = new TablaTokens();
    private int finalLine;

    public Aplicacion(Automata automata, MatrizTransicion matriz) {
        this.automata = automata;
        this.matriz = matriz;
    }

    public static void main(String[] args) {
        try {
            int codigo = run(args);
            if (codigo != 0) System.exit(codigo);
        } catch (IOException | java.nio.file.InvalidPathException e) {
            System.err.println("Entrada/salida: " + e.getMessage());
            System.exit(2);
        }
    }

    private static boolean isLineBreak(char c) {
        return c == '\r' || c == '\n';
    }

    private static boolean endsOperand(int token) {
        return token == Tokens.IDENTIFICADOR || token == Tokens.CTE_ENTERA || token == Tokens.CTE_REAL
                || token == Tokens.CTE_STRING || token == Tokens.PARENTESIS_CIERRA
                || token == Tokens.CORCHETE_CIERRA || token == Tokens.SUMA_SUMA || token == Tokens.RESTA_RESTA;
    }

    private static int run(String[] args) throws IOException {
        boolean lexerOnly = args.length > 0 && "--solo-lexico".equals(args[0]);
        int inicio = lexerOnly ? 1 : 0;
        if (args.length - inicio > 2 || (args.length > inicio && args[inicio].startsWith("--"))) {
            System.err.println("Uso: java Aplicacion [--solo-lexico] [entrada.txt] [directorio-salida]");
            return 2;
        }
        String defaultInput = lexerOnly ? "entrada.txt" : "programa.txt";
        String outputMode = lexerOnly ? "solo-lexico" : "lexico-y-sintaxis";
        Path entrada = args.length > inicio ? Path.of(args[inicio]) : Path.of("entradas", defaultInput);
        Path salida = args.length > inicio + 1 ? Path.of(args[inicio + 1]) : Path.of("salida", outputMode);

        Automata automata = new Automata();
        automata.construirAutomata();

        MatrizTransicion matriz = new MatrizTransicion(automata);
        matriz.construir();

        Aplicacion app = new Aplicacion(automata, matriz);
        app.escanear(Files.readString(entrada, StandardCharsets.UTF_8));
        List<TablaTokens.Entrada> tokens = app.tabla.getEntradas();
        List<String> errores = new ArrayList<>();
        for (TablaTokens.Entrada token : tokens) {
            if (token.token == Tokens.ERROR) {
                errores.add("Lexico: linea " + token.linea + ", token " + token.posicion
                        + ": lexema no valido '" + token.cadena + "'");
            }
        }
        if (errores.isEmpty() && !lexerOnly) {
            try {
                new SyntaxAnalyzer(tokens, app.finalLine).analyze();
            } catch (SyntaxAnalyzer.SyntaxException e) {
                errores.add("Sintaxis: " + e.getMessage());
            }
        }

        String exito = lexerOnly ? "Lexico correcto" : "Lexico y sintaxis correctos";
        Files.createDirectories(salida);
        String[] nombres = {"automata.txt", "matriz_transiciones.txt", "tabla_tokens.txt", "diagnostico.txt"};
        for (String nombre : nombres) {
            Path destino = salida.resolve(nombre);
            if (Files.exists(destino) && Files.isSameFile(entrada, destino)) {
                throw new IOException("la salida no puede sobrescribir la entrada: " + destino);
            }
        }
        Files.writeString(salida.resolve(nombres[0]), automata.exportarTexto());
        Files.writeString(salida.resolve(nombres[1]), matriz.exportarTexto());
        Files.writeString(salida.resolve(nombres[2]), app.tabla.exportarTexto());
        Files.write(salida.resolve(nombres[3]), errores.isEmpty() ? List.of(exito) : errores);

        if (errores.isEmpty()) System.out.println(exito);
        else errores.forEach(System.err::println);
        System.out.println("Reportes generados en: " + salida);
        return errores.isEmpty() ? 0 : 1;
    }

    public void escanear(String codigo) {
        tabla.clear();
        int i = codigo.startsWith("\uFEFF") ? 1 : 0;
        int linea = 1;
        int n = codigo.length();
        int anterior = 0;

        while (i < n) {
            char c = codigo.charAt(i);

            if (isLineBreak(c)) {
                if (c == '\r' && i + 1 < n && codigo.charAt(i + 1) == '\n') i++;
                linea++;
                i++;
                continue;
            }
            if (c == ' ' || c == '\t') { i++; continue; }

            if (c == '/' && i + 1 < n && codigo.charAt(i + 1) == '/') {
                while (i < n && !isLineBreak(codigo.charAt(i))) i++;
                continue;
            }

            if (c == '"') {
                ResultadoEscaneo r = escanearConAutomata(codigo, i);
                if (r.reconocido) {
                    String contenido = r.lexema.substring(1, r.lexema.length() - 1);
                    tabla.agregar(contenido, Tokens.CTE_STRING, linea);
                    anterior = Tokens.CTE_STRING;
                    i = r.nuevaPosicion;
                } else {
                    int finLinea = i;
                    while (finLinea < n && !isLineBreak(codigo.charAt(finLinea))) finLinea++;
                    tabla.agregar(codigo.substring(i, finLinea), Tokens.ERROR, linea);
                    anterior = Tokens.ERROR;
                    i = finLinea;
                }
                continue;
            }

            if (SIMBOLOS_SIMPLES.containsKey(c)) {
                anterior = SIMBOLOS_SIMPLES.get(c);
                tabla.agregar(String.valueOf(c), anterior, linea);
                i++;
                continue;
            }

            ResultadoEscaneo r = escanearConAutomata(codigo, i, !endsOperand(anterior));
            if (r.reconocido) {
                int fin = r.nuevaPosicion;
                if (r.token == Tokens.CTE_ENTERA || r.token == Tokens.CTE_REAL) {
                    while (fin < n && (Character.isLetterOrDigit(codigo.charAt(fin)) || codigo.charAt(fin) == '.')) {
                        // Incluye el signo del exponente en el diagnóstico de una notación no permitida.
                        char parte = codigo.charAt(fin++);
                        if ((parte == 'e' || parte == 'E') && fin < n
                                && (codigo.charAt(fin) == '+' || codigo.charAt(fin) == '-')) fin++;
                    }
                }
                anterior = fin == r.nuevaPosicion ? r.token : Tokens.ERROR;
                tabla.agregar(codigo.substring(i, fin), anterior, linea);
                i = fin;
            } else {
                anterior = Tokens.ERROR;
                tabla.agregar(String.valueOf(c), Tokens.ERROR, linea);
                i++;
            }
        }
        finalLine = linea;
    }

    private static class ResultadoEscaneo {
        boolean reconocido;
        String lexema;
        int token;
        int nuevaPosicion;
    }

    private ResultadoEscaneo escanearConAutomata(String codigo, int inicio) {
        return escanearConAutomata(codigo, inicio, true);
    }

    private ResultadoEscaneo escanearConAutomata(String codigo, int inicio, boolean puedeLlevarSigno) {
        int n = codigo.length();
        int estado = 0;
        int j = inicio;

        int ultimoEstadoFinal = -1;
        int ultimaPosicionFinal = -1;

        while (j < n) {
            char c = codigo.charAt(j);

            String clase = MatrizTransicion.claseDe(c);
            if (!puedeLlevarSigno && j == inicio + 1
                    && (codigo.charAt(inicio) == '+' || codigo.charAt(inicio) == '-')
                    && ("digito".equals(clase) || "punto".equals(clase))) break;
            int siguiente = matriz.siguienteEstado(estado, clase);
            if (siguiente == Tokens.ERROR) break;

            estado = siguiente;
            j++;

            if (automata.get(estado).esFinal) {
                ultimoEstadoFinal = estado;
                ultimaPosicionFinal = j;
            }
        }

        ResultadoEscaneo r = new ResultadoEscaneo();
        if (ultimoEstadoFinal == -1) {
            r.reconocido = false;
            return r;
        }

        String lexema = codigo.substring(inicio, ultimaPosicionFinal);
        int token = automata.get(ultimoEstadoFinal).tokenSiFinal;

        if (token == Tokens.IDENTIFICADOR) {
            Integer reservada = Tokens.codigoReservada(lexema);
            if (reservada != null) token = reservada;
        } else if (token == Tokens.CTE_ENTERA) {
            BigInteger valor = new BigInteger(lexema);
            if (valor.compareTo(ENTERO_MIN) < 0 || valor.compareTo(ENTERO_MAX) > 0) {
                token = Tokens.CTE_REAL;
            }
        }

        r.reconocido = true;
        r.lexema = lexema;
        r.token = token;
        r.nuevaPosicion = ultimaPosicionFinal;
        return r;
    }
}