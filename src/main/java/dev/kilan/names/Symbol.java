package dev.kilan.names;

import dev.kilan.syntax.Ast.Declaration;

/** @param origin the enum or union that brought the name along, or null if it was declared or imported itself */
public record Symbol(SourceFile file, Declaration declaration, String origin) {}
