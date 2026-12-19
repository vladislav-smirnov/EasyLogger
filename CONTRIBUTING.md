# Contributing to EasyLogger

Thank you for helping improve EasyLogger! Use English for documentation, code comments, diagnostics, issues and pull requests. Please follow the [Code of Conduct](CODE_OF_CONDUCT.md).

## 🐛 Report a bug

Include a minimal reproducer, the command you ran, the expected result and the actual output. List the EasyLogger, Kotlin, Gradle and JDK versions. For Android, include the Android Gradle Plugin version and build variant. Replace sensitive arguments and return values in logs with sample data.

## 🧪 Check your changes

Use the Gradle wrapper from the repository root. Choose the checks that cover your changes.

For compiler or Gradle plugin changes, use JDK 17. These checks run without an Android SDK.

```sh
./gradlew -PincludeAndroid=false :sample:run
./gradlew -p plugins check --warning-mode all
```

For Android changes, run Gradle on JDK 21 with JDK 17 available as a toolchain. Install Android SDK Platform 36 and Build Tools 36.0.0. See the [Android setup](README.md#-android-sample).

```sh
./gradlew -PincludeAndroid=true :sample-android:testDebugUnitTest :sample-android:lintDebug
./gradlew -p plugins :gradle-plugin:androidFunctionalTest
```

For changes to the Python validators, run the tests with Python 3.11 or later.

```sh
python3 -m unittest discover -s .github/scripts/tests -v
```

For changes to artifact coordinates, dependencies or publishing, run the [release checks](README.md#-release-checks) against independent consumers.

## 🤝 Submit a pull request

Keep the change focused, match the surrounding code style and run `git diff --check`. Include a regression test for bug fixes and update the README when user-facing behavior changes.

Use [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/) for commit messages and PR titles. Choose a scope that identifies the affected component.

- `fix(compiler): preserve the return value after finally`
- `test(gradle): cover flavored Android builds`
- `docs: clarify the JDK requirements for Android`

Describe the problem, explain the change and list the checks you ran. Highlight any compatibility changes and mention checks you could not run locally.
