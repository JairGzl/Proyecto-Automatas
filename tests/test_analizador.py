import os
import re
import shutil
from pathlib import Path
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
SAMPLES = ROOT / 'archivos proyecto' / 'Pruebas-AD2026'


class AnalyzerTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.temp = tempfile.TemporaryDirectory(dir=os.environ.get('AUTOMATAS_TEMP'))
        cls.addClassCleanup(cls.temp.cleanup)
        cls.work = Path(cls.temp.name)
        cls.build = cls.work / 'build'
        cls.build.mkdir()
        subprocess.run(['javac', '--release', '11', '-Xlint:all', '-encoding', 'UTF-8',
                        '-d', str(cls.build), *sorted(map(str, (ROOT / 'Proyecto Automatas').glob('*.java')))],
                       check=True, timeout=30)

    def run_app(self, source, *flags):
        return subprocess.run(['java', '-cp', str(self.build), 'Aplicacion', *flags,
                               str(source), str(self.work / 'out')], cwd=ROOT,
                              capture_output=True, encoding='utf-8', timeout=10)

    def analyze(self, content, *flags):
        source = self.work / 'fuente.txt'
        source.write_bytes(content.encode('utf-8'))
        return self.run_app(source, *flags)

    def statements(self, text):
        return self.analyze('public class Demo() { public void main() {\n' + text + '\n} }')

    def test_official_valid_samples(self):
        for name in ('pruebas-AD2026.txt', 'pruebas-AD2026-3.txt', 'pruebas-AD2026-4.txt'):
            with self.subTest(name=name):
                result = self.run_app(SAMPLES / name)
                self.assertEqual(result.returncode, 0, result.stderr)
                self.assertIn('Lexico y sintaxis correctos', result.stdout)

    def test_readint_is_not_a_reserved_reader(self):
        result = self.run_app(SAMPLES / 'pruebas-AD2026-2.txt')
        self.assertEqual(result.returncode, 1, result.stderr)
        self.assertIn('linea 20', result.stderr)
        self.assertIn('nextInt()', result.stderr)

    def test_corrected_factorial_fixture(self):
        sample = (SAMPLES / 'pruebas-AD2026-2.txt').read_text(encoding='utf-8-sig')
        result = self.analyze(sample.replace('readInt', 'nextInt').replace('calF(  )', 'calF(int n)'))
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_signs_and_integer_range(self):
        result = self.statements('int x; x=5-5; x=-32768; x=+32767; x=-32769; x=32768; x=+.5; x=5+-2;')
        self.assertEqual(result.returncode, 0, result.stderr)
        table = (self.work / 'out' / 'tabla_tokens.txt').read_text(encoding='utf-8')
        for value, kind in [('-', '-32'), ('-32768', '-71'), ('+32767', '-71'),
                            ('-32769', '-72'), ('32768', '-72'), ('+.5', '-72'), ('-2', '-71')]:
            self.assertRegex(table, rf'(?m)^{re.escape(value)}\s+.*\({kind}\)')

    def test_constructs_and_precedence(self):
        result = self.analyze('''public class Demo() {
          int a[][], b; double r; String line;
          public int f(int n, String t) { println(n,t); }
          public void main() {
            a = new int[3][b]; a[0][b] = nextInt(); line = nextLine(); r = nextDouble();
            do { b--; } while (b > 0);
            while b < 3 { ++b; }
            if (!(b < 2 || b > 4) && (b+1)*2 != 0) { a[1][b]+=3; } else { b-=2; }
            f(a[1][b], line);
            switch (b) { case -1: println("case", b); case 2: b=0; default: println("fin"); }
          }
        }''')
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_pdf_switch_without_opening_brace(self):
        result = self.statements('switch (x) case 1: x=2; }')
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_rejects_wrong_syntax(self):
        for text in ('x = (1 + 2;', 'x = 1 < 2;', 'if (x) { x=2; }',
                     'if (x<2 && x) { x=2; }', 'if (x<2) { }', 'x[1.5]=2;',
                     'x[0]=new int[2];', 'foo();', 'foo(2);', 'println();',
                     'switch (x) { default: println(x); }', 'x=nextInt(1);',
                     'x=2 x=3;', 'x=+y;', 'x=1 2;'):
            with self.subTest(text=text):
                result = self.statements(text)
                self.assertEqual(result.returncode, 1, result.stderr)
                self.assertIn('Sintaxis:', result.stderr)

    def test_requires_class_method_and_end_of_input(self):
        for text in ('', 'public class X() {}', 'public class X {}',
                     'public class X() { public void f() {} }',
                     'public class X() { public void f() { int x; } } basura'):
            with self.subTest(text=text):
                result = self.analyze(text)
                self.assertEqual(result.returncode, 1, result.stderr)
                self.assertIn('Sintaxis:', result.stderr)

    def test_lexical_errors_and_line_endings(self):
        for invalid in ('5.', '1e-3', '7abc', '1.2.3', 'a_b', '&', '|', '@', '"sin cerrar'):
            with self.subTest(invalid=invalid):
                result = self.analyze('\ufeff// comentario\r\n// otro\r' + invalid)
                self.assertEqual(result.returncode, 1, result.stderr)
                self.assertIn('Lexico: linea 3', result.stderr)
                self.assertNotIn('Sintaxis:', result.stderr)

    def test_lexical_only_preserves_exports(self):
        result = self.analyze('"texto // literal" .5 - .5 // comentario\r"otra"', '--solo-lexico')
        self.assertEqual(result.returncode, 0, result.stderr)
        out = self.work / 'out'
        for name in ('automata.txt', 'matriz_transiciones.txt', 'tabla_tokens.txt', 'diagnostico.txt'):
            self.assertTrue((out / name).is_file(), name)
        table = (out / 'tabla_tokens.txt').read_text(encoding='utf-8')
        self.assertRegex(table, r'(?m)^otra[ \t]+Cte_string.*[ \t]2[ \t]*$')
        self.assertNotIn('comentario', table)

    def test_default_program(self):
        default_dir = self.work / 'entradas'
        default_dir.mkdir(exist_ok=True)
        shutil.copyfile(SAMPLES / 'pruebas-AD2026-3.txt', default_dir / 'programa.txt')
        result = subprocess.run(['java', '-cp', str(self.build), 'Aplicacion'],
                                cwd=self.work, capture_output=True, encoding='utf-8', timeout=10)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn('Lexico y sintaxis correctos', result.stdout)

    def test_default_run_overwrites_reports(self):
        default_dir = self.work / 'entradas'
        default_dir.mkdir(exist_ok=True)
        source = default_dir / 'programa.txt'
        shutil.copyfile(SAMPLES / 'pruebas-AD2026-3.txt', source)
        command = ['java', '-cp', str(self.build), 'Aplicacion']
        expected = {'automata.txt', 'matriz_transiciones.txt', 'tabla_tokens.txt', 'diagnostico.txt'}
        output = self.work / 'salida' / 'lexico-y-sintaxis'
        first = subprocess.run(command, cwd=self.work, capture_output=True, encoding='utf-8', timeout=10)
        self.assertEqual(first.returncode, 0, first.stderr)
        self.assertEqual({item.name for item in output.iterdir()}, expected)
        for name in expected:
            (output / name).write_text('CONTENIDO ANTERIOR\n' * 2000, encoding='utf-8')
        source.write_text('@\n', encoding='utf-8')
        second = subprocess.run(command, cwd=self.work, capture_output=True, encoding='utf-8', timeout=10)
        self.assertEqual(second.returncode, 1, second.stderr)
        self.assertEqual({item.name for item in output.iterdir()}, expected)
        for name in expected:
            text = (output / name).read_text(encoding='utf-8')
            self.assertTrue(text, name)
            self.assertNotIn('CONTENIDO ANTERIOR', text, name)
        self.assertIn('Lexico:', (output / 'diagnostico.txt').read_text(encoding='utf-8'))

    def test_default_lexical_run_keeps_separate_reports(self):
        default_dir = self.work / 'entradas'
        default_dir.mkdir(exist_ok=True)
        source = default_dir / 'entrada.txt'
        source.write_text('identificador', encoding='utf-8')
        command = ['java', '-cp', str(self.build), 'Aplicacion', '--solo-lexico']
        first = subprocess.run(command, cwd=self.work, capture_output=True, encoding='utf-8', timeout=10)
        self.assertEqual(first.returncode, 0, first.stderr)
        output = self.work / 'salida' / 'solo-lexico'
        expected = {'automata.txt', 'matriz_transiciones.txt', 'tabla_tokens.txt', 'diagnostico.txt'}
        self.assertEqual({item.name for item in output.iterdir()}, expected)
        full_report = self.work / 'salida' / 'lexico-y-sintaxis' / 'diagnostico.txt'
        full_report.parent.mkdir(exist_ok=True)
        full_report.write_text('Reporte del otro modo', encoding='utf-8')
        source.write_text('@\n', encoding='utf-8')
        second = subprocess.run(command, cwd=self.work, capture_output=True, encoding='utf-8', timeout=10)
        self.assertEqual(second.returncode, 1, second.stderr)
        self.assertEqual({item.name for item in output.iterdir()}, expected)
        self.assertIn('Lexico:', (output / 'diagnostico.txt').read_text(encoding='utf-8'))
        self.assertEqual(full_report.read_text(encoding='utf-8'), 'Reporte del otro modo')

    def test_output_cannot_overwrite_source(self):
        source = self.work / 'out' / 'diagnostico.txt'
        source.parent.mkdir(exist_ok=True)
        content = 'public class Demo() { public void main() { println("hola"); } }'
        source.write_text(content, encoding='utf-8')
        result = self.run_app(source)
        self.assertEqual(result.returncode, 2, result.stderr)
        self.assertIn('no puede sobrescribir la entrada', result.stderr)
        self.assertEqual(source.read_text(encoding='utf-8'), content)

    def test_missing_file_has_clean_diagnostic(self):
        result = self.run_app(self.work / 'no-existe.txt')
        self.assertEqual(result.returncode, 2, result.stderr)
        self.assertIn('Entrada/salida:', result.stderr)
        self.assertNotIn('Exception', result.stderr)

    def test_deep_nesting_is_reported(self):
        result = self.statements('x=' + '(' * 5000 + '1' + ')' * 5000 + ';')
        self.assertEqual(result.returncode, 1, result.stderr)
        self.assertIn('anidamiento', result.stderr)
        self.assertNotIn('StackOverflowError', result.stderr)


if __name__ == '__main__':
    unittest.main(verbosity=2)
