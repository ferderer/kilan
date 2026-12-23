package dev.kilan.names;

import java.util.List;
import java.util.Map;

/**
 * A package, or the application around all packages.
 *
 * @param name null for the application
 * @param dependencies versions by package name
 */
record Package(List<String> path, String name, Map<String, String> dependencies) {}
