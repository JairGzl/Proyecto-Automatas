import java.util.List;

/** Valida la estructura del programa sin ejecutarlo ni comprobar sus tipos. */
public final class SyntaxAnalyzer {
    private static final int EOF = 0;
    private static final int MAX_NESTING = 128;
    private static final int RELATIONAL_PRECEDENCE = 3;

    private final List<TablaTokens.Entrada> tokens;
    private final int finalLine;
    private int position;
    private int depth;

    public SyntaxAnalyzer(List<TablaTokens.Entrada> tokens, int finalLine) {
        this.tokens = List.copyOf(tokens);
        this.finalLine = finalLine;
    }

    public void analyze() throws SyntaxException {
        requireWord("public");
        requireWord("class");
        require(Tokens.IDENTIFICADOR);
        require(Tokens.PARENTESIS_ABRE);
        require(Tokens.PARENTESIS_CIERRA);
        require(Tokens.LLAVE_ABRE);
        while (isType()) declaration();
        do { method(); } while (isWord("public"));
        require(Tokens.LLAVE_CIERRA);
        require(EOF);
    }

    private void method() throws SyntaxException {
        requireWord("public");
        if (!matchWord("void")) type();
        require(Tokens.IDENTIFICADOR);
        require(Tokens.PARENTESIS_ABRE);
        if (current() != Tokens.PARENTESIS_CIERRA) {
            do {
                type();
                require(Tokens.IDENTIFICADOR);
            } while (match(Tokens.COMA));
        }
        require(Tokens.PARENTESIS_CIERRA);
        block();
    }

    private void block() throws SyntaxException {
        require(Tokens.LLAVE_ABRE);
        statements();
        require(Tokens.LLAVE_CIERRA);
    }

    private void statements() throws SyntaxException {
        statement();
        while (current() != Tokens.LLAVE_CIERRA && current() != EOF
                && !isWord("case") && !isWord("default")) statement();
    }

    private void statement() throws SyntaxException {
        enter();
        try {
            if (isType()) {
                declaration();
            } else if (matchWord("println")) {
                require(Tokens.PARENTESIS_ABRE);
                do {
                    if (isLiteral(current())) position++;
                    else reference();
                } while (match(Tokens.COMA));
                require(Tokens.PARENTESIS_CIERRA);
                require(Tokens.PYCOMA);
            } else if (matchWord("if")) {
                condition();
                block();
                if (matchWord("else")) block();
            } else if (matchWord("while")) {
                condition();
                block();
            } else if (matchWord("do")) {
                block();
                requireWord("while");
                condition();
                require(Tokens.PYCOMA);
            } else if (matchWord("switch")) {
                switchStatement();
            } else if (match(Tokens.SUMA_SUMA) || match(Tokens.RESTA_RESTA)) {
                reference();
                require(Tokens.PYCOMA);
            } else if (current() == Tokens.IDENTIFICADOR) {
                identifierStatement();
            } else {
                throw error("se esperaba una sentencia");
            }
        } finally {
            depth--;
        }
    }

    private void declaration() throws SyntaxException {
        type();
        do {
            require(Tokens.IDENTIFICADOR);
            while (match(Tokens.CORCHETE_ABRE)) require(Tokens.CORCHETE_CIERRA);
        } while (match(Tokens.COMA));
        require(Tokens.PYCOMA);
    }

    private void identifierStatement() throws SyntaxException {
        require(Tokens.IDENTIFICADOR);
        if (match(Tokens.PARENTESIS_ABRE)) {
            do { reference(); } while (match(Tokens.COMA));
            require(Tokens.PARENTESIS_CIERRA);
        } else {
            boolean indexed = indices();
            if (match(Tokens.IGUAL)) {
                if (isWord("new")) {
                    if (indexed) throw error("new requiere un identificador sin indices a la izquierda");
                    position++;
                    type();
                    do {
                        require(Tokens.CORCHETE_ABRE);
                        if (isLiteral(current()) || current() == Tokens.IDENTIFICADOR) position++;
                        else throw error("se esperaba un identificador o constante como dimension");
                        require(Tokens.CORCHETE_CIERRA);
                    } while (current() == Tokens.CORCHETE_ABRE);
                } else if (matchWord("nextLine") || matchWord("nextInt") || matchWord("nextDouble")) {
                    require(Tokens.PARENTESIS_ABRE);
                    require(Tokens.PARENTESIS_CIERRA);
                } else {
                    if (current() == Tokens.IDENTIFICADOR && "readInt".equals(tokens.get(position).cadena)
                            && position + 1 < tokens.size()
                            && tokens.get(position + 1).token == Tokens.PARENTESIS_ABRE) {
                        throw error("readInt() no es una operacion de lectura; use nextInt()");
                    }
                    arithmeticExpression();
                }
            } else if (match(Tokens.SUMA_IGUAL) || match(Tokens.RESTA_IGUAL)) {
                arithmeticExpression();
            } else if (!match(Tokens.SUMA_SUMA) && !match(Tokens.RESTA_RESTA)) {
                throw error("se esperaba una asignacion o un operador de incremento/decremento");
            }
        }
        require(Tokens.PYCOMA);
    }

    private void switchStatement() throws SyntaxException {
        require(Tokens.PARENTESIS_ABRE);
        require(Tokens.IDENTIFICADOR);
        require(Tokens.PARENTESIS_CIERRA);
        // El diagrama omite '{' pero incluye '}'; acepta también la variante con ambas llaves.
        match(Tokens.LLAVE_ABRE);
        do {
            requireWord("case");
            if (!isLiteral(current())) throw error("se esperaba una constante despues de case");
            position++;
            require(Tokens.DOSPUNTOS);
            statements();
        } while (isWord("case"));
        if (matchWord("default")) {
            require(Tokens.DOSPUNTOS);
            statements();
        }
        require(Tokens.LLAVE_CIERRA);
    }

    private void reference() throws SyntaxException {
        require(Tokens.IDENTIFICADOR);
        indices();
    }

    private boolean indices() throws SyntaxException {
        boolean indexed = false;
        while (match(Tokens.CORCHETE_ABRE)) {
            indexed = true;
            if (!match(Tokens.IDENTIFICADOR)) require(Tokens.CTE_ENTERA);
            require(Tokens.CORCHETE_CIERRA);
        }
        return indexed;
    }

    private void arithmeticExpression() throws SyntaxException {
        if (expression(1)) throw error("se esperaba una expresion aritmetica, no una condicion");
    }

    private void condition() throws SyntaxException {
        if (!expression(1)) throw error("se esperaba una condicion con comparacion relacional");
    }

    /** Devuelve true si la expresión es una condición; no evalúa valores ni tipos. */
    private boolean expression(int minimum) throws SyntaxException {
        enter();
        try {
            boolean condition = operand();
            int level;
            while ((level = precedence(current())) >= minimum) {
                position++;
                boolean right = expression(level + 1);
                boolean logicalOperator = level < RELATIONAL_PRECEDENCE;
                if (condition != logicalOperator || right != logicalOperator) {
                    throw error(logicalOperator ? "el operador logico requiere dos condiciones"
                            : "el operador requiere dos expresiones aritmeticas");
                }
                condition = level <= RELATIONAL_PRECEDENCE;
            }
            return condition;
        } finally {
            depth--;
        }
    }

    private boolean operand() throws SyntaxException {
        if (match(Tokens.NOT_LOGICO)) {
            if (!expression(RELATIONAL_PRECEDENCE)) throw error("! requiere una condicion");
            return true;
        }
        if (match(Tokens.PARENTESIS_ABRE)) {
            boolean condition = expression(1);
            require(Tokens.PARENTESIS_CIERRA);
            return condition;
        }
        if (isLiteral(current())) position++;
        else if (current() == Tokens.IDENTIFICADOR) reference();
        else throw error("se esperaba una constante, un identificador o '('");
        return false;
    }

    private static int precedence(int token) {
        switch (token) {
            case Tokens.OR_LOGICO: return 1;
            case Tokens.AND_LOGICO: case Tokens.NOT_LOGICO: return 2;
            case Tokens.MENOR: case Tokens.MENOR_IGUAL: case Tokens.MAYOR: case Tokens.MAYOR_IGUAL:
            case Tokens.IGUAL_IGUAL: case Tokens.DIFERENTE: return RELATIONAL_PRECEDENCE;
            case Tokens.SUMA: case Tokens.RESTA: return 4;
            case Tokens.MULTIPLICA: case Tokens.DIVIDE: case Tokens.PORCENTAJE: return 5;
            default: return 0;
        }
    }

    private boolean isType() {
        return isWord("int") || isWord("double") || isWord("String");
    }

    private void type() throws SyntaxException {
        if (!isType()) throw error("se esperaba un tipo: int, double o String");
        position++;
    }

    private static boolean isLiteral(int token) {
        return token == Tokens.CTE_ENTERA || token == Tokens.CTE_REAL || token == Tokens.CTE_STRING;
    }

    private void enter() throws SyntaxException {
        if (depth >= MAX_NESTING) throw error("limite de anidamiento excedido");
        depth++;
    }

    private int current() {
        return position < tokens.size() ? tokens.get(position).token : EOF;
    }

    private boolean match(int expected) {
        if (current() != expected) return false;
        if (expected != EOF) position++;
        return true;
    }

    private void require(int expected) throws SyntaxException {
        if (!match(expected)) throw error("se esperaba " + (expected == EOF
                ? "el fin de archivo" : "'" + Tokens.nombre(expected) + "'"));
    }

    private boolean isWord(String word) {
        return current() == Tokens.codigoReservada(word);
    }

    private boolean matchWord(String word) {
        return match(Tokens.codigoReservada(word));
    }

    private void requireWord(String word) throws SyntaxException {
        require(Tokens.codigoReservada(word));
    }

    private SyntaxException error(String message) {
        if (current() == EOF) return new SyntaxException("linea " + finalLine + ": " + message
                + "; se encontro el fin de archivo");
        TablaTokens.Entrada tokenEntry = tokens.get(position);
        return new SyntaxException("linea " + tokenEntry.linea + ", token " + tokenEntry.posicion + ": "
                + message + "; se encontro '" + tokenEntry.cadena + "'");
    }

    public static final class SyntaxException extends Exception {
        private static final long serialVersionUID = 1L;

        private SyntaxException(String message) {
            super(message);
        }
    }
}
