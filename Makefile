.PHONY: native build test package example clean

MVN ?= ./mvnw

# Build the native engine for the host platform into runtimes/<os>-<arch>.
native:
	bash build/build-native.sh

# Compile the library (the native engine is only required to run, not build).
build:
	$(MVN) compile

# Build the native engine, then run the test suite against it.
test: native
	$(MVN) test

# Run the example (installs the library into the local Maven repository first).
example: native
	$(MVN) -q install -DskipTests
	$(MVN) -q -f examples/basic/pom.xml compile exec:java

# Produce the jar (expects runtimes/ to be populated for the targets you want to
# ship; CI builds these per platform).
package:
	$(MVN) package -DskipTests

clean:
	$(MVN) clean
	rm -rf runtimes examples/basic/target
