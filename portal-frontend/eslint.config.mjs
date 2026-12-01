/*
 * ESLint configuration for Civitas Core Platform V2
 * Next.js + TypeScript + Prettier (native flat config)
 *
 * This config is not immutable.
 * If some rules don't make sense or can be improved,
 * we can change them in consultation with the team.
 *
 * Note: eslint-config-next v16 ships a native flat config, so the previous
 * `@eslint/eslintrc` FlatCompat bridge is no longer needed. The config below
 * spreads the Next.js config directly and layers our own rules on top.
 */

import tsPlugin from '@typescript-eslint/eslint-plugin'
import nextVitals from 'eslint-config-next/core-web-vitals'
import prettierConfig from 'eslint-config-prettier'
import jestPlugin from 'eslint-plugin-jest'
import prettierPlugin from 'eslint-plugin-prettier'
import reactHooks from 'eslint-plugin-react-hooks'
import simpleImportSort from 'eslint-plugin-simple-import-sort'
import unusedImports from 'eslint-plugin-unused-imports'

import messages from './src/messages/de.json' with { type: 'json' }

// @typescript-eslint "recommended" rule set (eslint-recommended off-switches +
// the recommended TS rules). The plugin itself is registered in the config
// object below, since flat config resolves a rule's plugin within the same
// object. The base entry [0] (plugin + parser registration) is dropped because
// those are already provided by eslint-config-next.
const tsRecommendedRules = {
  ...tsPlugin.configs['flat/recommended'][1].rules,
  ...tsPlugin.configs['flat/recommended'][2].rules,
}

const MESSAGE_KEY = `/^(${Object.keys(messages).join('|')})\\./`
const UNMARKED_KEY = `:matches(Literal[value=${MESSAGE_KEY}], TemplateLiteral[quasis.0.value.raw=${MESSAGE_KEY}]):not(TSSatisfiesExpression[typeAnnotation.typeName.name='MessageKey'] > *)`
const MARK_MESSAGE_KEY = 'Write a translation key as `key satisfies MessageKey`, so the type check verifies it.'

const eslintConfig = [
  {
    ignores: [
      'src/components/ui/**',
      // machine-generated CORE types: snake_case schema keys + generator-controlled ordering.
      // Tests next to them stay linted.
      'src/generated/**/!(*.test).ts',
      'scripts/**',
      'eslint.config.mjs',
      'next-env.d.ts',
      '.next',
      'coverage',
      'playwright/.auth/**',
      'playwright-report',
    ],
  },

  // Next.js recommended (core-web-vitals). Registers the react, react-hooks,
  // import, jsx-a11y, @next/next and @typescript-eslint plugins + the TS parser.
  ...nextVitals,

  // eslint-plugin-react-hooks v7 turns on the new React Compiler lint rules in
  // its "recommended" set. These were not enforced with react-hooks v5 (the
  // previous version), so we keep the prior scope — rules-of-hooks (error) and
  // exhaustive-deps (warn) — and disable the newly introduced rules. Adopting
  // the React Compiler rules should be handled as a separate effort.
  {
    files: ['**/*.{ts,tsx}'],
    plugins: { 'react-hooks': reactHooks },
    rules: {
      'react-hooks/static-components': 'off',
      'react-hooks/use-memo': 'off',
      'react-hooks/void-use-memo': 'off',
      'react-hooks/preserve-manual-memoization': 'off',
      'react-hooks/incompatible-library': 'off',
      'react-hooks/immutability': 'off',
      'react-hooks/globals': 'off',
      'react-hooks/refs': 'off',
      'react-hooks/set-state-in-effect': 'off',
      'react-hooks/error-boundaries': 'off',
      'react-hooks/purity': 'off',
      'react-hooks/set-state-in-render': 'off',
      'react-hooks/unsupported-syntax': 'off',
      'react-hooks/config': 'off',
      'react-hooks/gating': 'off',
    },
  },

  // Project-wide custom rules (TypeScript sources), plus the @typescript-eslint
  // recommended rules (registered together with the plugin in this object).
  {
    files: ['**/*.{ts,tsx}'],
    languageOptions: {
      ecmaVersion: 2022,
      sourceType: 'module',
      parserOptions: {
        project: './tsconfig.eslint.json',
        tsconfigRootDir: import.meta.dirname,
      },
    },
    plugins: {
      '@typescript-eslint': tsPlugin,
      'unused-imports': unusedImports,
      'simple-import-sort': simpleImportSort,
    },
    rules: {
      ...tsRecommendedRules,

      // ===================================================
      // NAMING CONVENTIONS
      // ===================================================

      '@typescript-eslint/naming-convention': [
        'error',
        // variables: camelCase, PascalCase for Components or UPPER_CASE for constants
        {
          selector: 'variable',
          format: ['camelCase', 'PascalCase', 'UPPER_CASE'],
          leadingUnderscore: 'allow',
        },
        {
          selector: 'objectLiteralProperty',
          format: null, // no check
          filter: {
            regex: '^--', // CSS custom properties starting with "--"
            match: true,
          },
        },
        {
          selector: 'objectLiteralProperty',
          format: null, // no check - HTTP headers use kebab-case
          filter: {
            regex: '-', // Properties containing hyphens (e.g., 'Cache-Control', 'x-api-request')
            match: true,
          },
        },
        // functions: camelCase, react components: PascalCase
        {
          selector: 'function',
          format: ['camelCase', 'PascalCase'],
        },
        // parameters: camelCase, "_" allowed for unused parameters
        {
          selector: 'parameter',
          format: ['camelCase'],
          leadingUnderscore: 'allow',
        },
        // Classes, constructors, types: PascalCase
        {
          selector: 'typeLike',
          format: ['PascalCase'],
        },
        // Context: PascalCase
        {
          selector: 'variable',
          modifiers: ['const'],
          format: ['PascalCase'],
          filter: {
            regex: 'Context$', // Alles, was auf "Context" endet
            match: true,
          },
        },
        // Props: camelCase, except when containing React components, then PascalCase
        // UPPER_CASE allowed for const-object enums (e.g. PERMISSION_NAMES)
        {
          selector: 'property',
          format: ['camelCase', 'PascalCase', 'UPPER_CASE'],
        },
        // Booleans (variables) start with prefix is/has/should/can
        {
          selector: 'variable',
          types: ['boolean'],
          format: ['camelCase'],
          leadingUnderscore: 'allow',
          custom: {
            regex: '^(is|are|has|have|should|can)[A-Z].*$',
            match: true,
          },
          filter: {
            regex: '^(required|disabled|open|readOnly)$',
            match: false,
          },
        },
        // Booleans (parameters) start with prefix is/has/should/can
        {
          selector: 'parameter',
          types: ['boolean'],
          format: ['camelCase'],
          custom: {
            regex: '^(is|are|has|have|should|can)[A-Z].*$',
            match: true,
          },
          filter: {
            regex: '^(required|disabled|open|readOnly)$',
            match: false,
          },
        },
      ],

      // ===================================================
      // IMPORTS & EXPORTS
      // ===================================================

      // alphabetically sorted imports
      'simple-import-sort/imports': 'error',
      'simple-import-sort/exports': 'error',

      // remove unused imports
      'unused-imports/no-unused-imports': 'error',

      // warn when unused variables
      'unused-imports/no-unused-vars': [
        'warn',
        {
          vars: 'all',
          varsIgnorePattern: '^_', // Variablen mit "_" werden ignoriert
          args: 'after-used',
          argsIgnorePattern: '^_', // Funktionsargumente mit "_" werden ignoriert
        },
      ],

      // remove conflicting rule
      '@typescript-eslint/no-unused-vars': 'off',

      // no duplicated imports
      'import/no-duplicates': 'error',

      // remove conflicting rules
      'import/order': 'off',
      'sort-imports': 'off',

      // ===================================================
      // REACT
      // ===================================================

      // no index as key: <li key={index}>…</li>
      'react/no-array-index-key': 'warn',
      // no unnecessary <></>
      'react/jsx-no-useless-fragment': 'warn',
      // no unnecessary curly braces: <div>{"Hello"}</div> -> <div>Hello</div>
      'react/jsx-curly-brace-presence': 'warn',
      // boolean props start with prefix
      'react/boolean-prop-naming': [
        'warn',
        {
          rule: '^(is|are|has|have|should|can)[A-Z]([A-Za-z0-9]?)',
          validateNested: true,
        },
      ],

      // ===================================================
      // SECURITY - AR-2 COMPLIANCE
      // ===================================================

      // Prevent legacy client technologies (Flash, ActiveX, Java Applets)
      'react/forbid-elements': [
        'error',
        {
          forbid: [
            {
              element: 'object',
              message: 'Legacy <object> tag is forbidden (AR-2 compliance). Use modern alternatives.',
            },
            {
              element: 'embed',
              message: 'Legacy <embed> tag is forbidden (AR-2 compliance). Use modern alternatives.',
            },
            {
              element: 'applet',
              message: 'Legacy <applet> tag is forbidden (AR-2 compliance). Java applets are deprecated.',
            },
          ],
        },
      ],

      // ===================================================
      // CODE STYLE
      // ===================================================

      // no var → use let/const
      'no-var': 'error',
      'prefer-const': ['error', { destructuring: 'all' }],

      // enforce template strings
      'prefer-template': 'error',

      // prefer arrow functions
      'func-style': ['error', 'expression', { allowArrowFunctions: true }],
      'prefer-arrow-callback': ['error', { allowNamedFunctions: false }],
      'react/function-component-definition': [
        'error',
        {
          namedComponents: 'arrow-function',
          unnamedComponents: 'arrow-function',
        },
      ],
      // Don't include these file extensions in imports
      'import/extensions': [
        'error',
        'ignorePackages',
        {
          '': 'never',
          js: 'never',
          jsx: 'never',
          ts: 'never',
          tsx: 'never',
        },
      ],

      // allow dev dependencies in test and config files
      'import/no-extraneous-dependencies': [
        'error',
        {
          devDependencies: ['**/*.test.ts', '**/*.test.tsx', '**/*.config.js', '**/*.config.ts', 'e2e/**', 'playwright/**', 'src/test-support/**'],
        },
      ],
    },
  },

  // Zod and react-hook-form type error messages as plain strings, so only a marked key reaches the type check.
  {
    files: ['**/*.{ts,tsx}'],
    ignores: ['**/*.{spec,test,setup}.{ts,tsx}'],
    rules: {
      'no-restricted-syntax': [
        'error',
        { selector: `Program:has(ImportDeclaration[source.value='zod']) ${UNMARKED_KEY}`, message: MARK_MESSAGE_KEY },
        {
          selector: `CallExpression:matches([callee.name='setError'], [callee.property.name='setError']) Property[key.name='message'] ${UNMARKED_KEY}:not(CallExpression > *)`,
          message: MARK_MESSAGE_KEY,
        },
      ],
    },
  },

  // Prettier (turns off colliding rules + runs prettier as a lint rule).
  {
    files: ['**/*.{js,jsx,ts,tsx}'],
    plugins: { prettier: prettierPlugin },
    rules: {
      ...prettierConfig.rules, // turns off colliding eslint rules
      'prettier/prettier': [
        'warn',
        {
          semi: false, // no semicolons
          arrowParens: 'avoid',
        },
      ],
    },
  },

  // Tests: register the jest plugin and relax a few rules. Type-aware linting is
  // disabled here (project: null). The jest "recommended" rule set is not applied,
  // matching the previous config (whose rules override dropped those rules); the
  // project uses vitest, so jest version detection (no-deprecated-functions) must
  // not run.
  {
    files: ['**/*.{spec,test,setup}.{ts,tsx}'],
    plugins: { jest: jestPlugin },
    languageOptions: {
      parserOptions: {
        project: null,
      },
    },
    rules: {
      '@typescript-eslint/naming-convention': 'off',
      'import/no-extraneous-dependencies': 'off',
      'max-lines': 'off',
    },
  },
]

export default eslintConfig
