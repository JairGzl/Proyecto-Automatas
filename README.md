# Proyecto Autómatas — AD2026

Analizador léxico y sintáctico para el lenguaje de los PDF de `archivos proyecto/`. No ejecuta el programa fuente ni valida declaraciones, tipos, dimensiones válidas en tiempo de ejecución o firmas de métodos.

## Ejecutar Aplicacion.java desde VS Code

1. Abre la carpeta raíz `Proyecto-Automatas` en VS Code y asegúrate de tener la extensión Debugger for Java (incluida en Extension Pack for Java).
2. Abre `Proyecto Automatas/Aplicacion.java`. En **Ejecutar y depurar**, elige un modo y pulsa `Ctrl+F5`:

   | Configuración | Entrada predeterminada | Reportes |
   | --- | --- | --- |
   | **Aplicacion — Léxico y sintaxis** | `entradas/programa.txt` | `salida/lexico-y-sintaxis/` |
   | **Aplicacion — Solo léxico** | `entradas/entrada.txt` | `salida/solo-lexico/` |

3. Para probar otro programa, edita y guarda el archivo de entrada del modo elegido. Se sobrescriben los mismos cuatro reportes del modo activo (`automata.txt`, `matriz_transiciones.txt`, `tabla_tokens.txt` y `diagnostico.txt`), tanto si la prueba es válida como si falla el análisis. El otro modo conserva sus reportes.

## Demostración desde PowerShell en Visual Studio Code (Windows)

1. En VS Code, elige **Archivo → Abrir carpeta** y abre la raíz `C:\Users\Lenovo Yoga X380\Desktop\Tovexia\Proyecto-Automatas`, no la subcarpeta `Proyecto Automatas` donde están los `.java`.
2. Elige **Terminal → Nueva terminal** y selecciona **PowerShell**. Comprueba que `java -version` y `javac -version` respondan. Se necesita un JDK 11 o posterior en el `PATH`; para esta demostración no se requieren extensiones de VS Code.
3. Compila y ejecuta el ejemplo predeterminado:

   ```powershell
   javac --release 11 -encoding UTF-8 -Xlint:all -d build (Get-ChildItem 'Proyecto Automatas' -Filter '*.java').FullName
   if ($LASTEXITCODE -eq 0) { java -cp build Aplicacion }
   ```

   Revisa `salida/lexico-y-sintaxis/tabla_tokens.txt` y `salida/lexico-y-sintaxis/diagnostico.txt`. El analizador no pide un número ni ejecuta el `println` del ejemplo: solo valida el código.
4. Para mostrar un caso válido y uno inválido, ejecuta cada comando por separado y revisa `salida/lexico-y-sintaxis/diagnostico.txt` después de cada uno:

   ```powershell
   java -cp build Aplicacion 'archivos proyecto/Pruebas-AD2026/pruebas-AD2026-3.txt'
   java -cp build Aplicacion 'archivos proyecto/Pruebas-AD2026/pruebas-AD2026-2.txt'
   ```

   La prueba 3 debe aceptarse; la 2 debe señalar `readInt()` en la línea 20 y sugerir `nextInt()`. La segunda ejecución reemplaza los reportes de la primera.

Para analizar únicamente el léxico de `entradas/entrada.txt`:

```powershell
java -cp build Aplicacion --solo-lexico
```

Usa UTF-8. `diagnostico.txt` muestra el resultado, los errores léxicos o el primer error sintáctico. Si hay errores léxicos, no se ejecuta el análisis sintáctico. Los códigos de salida son `0` (válido), `1` (entrada inválida) y `2` (uso o E/S).

## Pruebas automatizadas

```powershell
python tests/test_analizador.py
```

Requiere Python 3.8+ y el JDK; no requiere paquetes externos. Compila con `--release 11 -Xlint:all` y usa un directorio temporal para clases y reportes. Las pruebas oficiales 1, 3 y 4 deben aceptarse. La 2 original debe señalar `readInt()` en la línea 20; otra prueba valida una variante con `nextInt()` y el parámetro `int n`, sin modificar el archivo original.

## Interpretaciones de los diagramas

- La clase requiere uno o más métodos públicos. Un cuerpo requiere al menos una sentencia; una declaración también cuenta como sentencia. Las llamadas usan al menos un identificador o acceso a arreglo como argumento. `println` admite además constantes.
- En `switch` se acepta tanto el diagrama sin `{` como la variante con ambas llaves. Se requiere al menos un `case` y se permite un `default` final.
- Las expresiones agrupan con paréntesis balanceados, con multiplicación/división/módulo antes que suma/resta, luego comparación y conectores lógicos. `!` se reconoce como negación y también entre comparaciones en la posición dibujada por `OP-LOG`. No se evalúa su resultado. `=`, `+=`, `-=` y `++`/`--` se interpretan como operadores de sentencia, no como operadores binarios aritméticos intercambiables.
- `private` y `return` se reconocen como palabras reservadas; no se aceptan como sentencias porque los diagramas no definen producciones para ellas. Los signos unidos a números se reconocen donde inicia un operando (`x=-5`); después de uno, funcionan como operadores (`x-5`).
- Para evitar desbordar la pila con entradas muy anidadas se emite un diagnóstico al superar la profundidad interna de 128.
