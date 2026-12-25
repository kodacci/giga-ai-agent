def PROJECT_VERSION
def DEPLOY_GIT_SCOPE
def CORE_APP_IMAGE_TAG
def CORE_DB_MIGRATE_IMAGE_TAG
def ESCAPED_JOB_NAME
def MARKDOWN_ESCAPE_CHARS = ['_', '*', '[', ']', '(', ')', '~', '`', '>', '#', '+', '-', '=', '|', '{', '}', '.', '!'] as Set

static def genImageTag(name, scope, version, buildNumber) {
    return 'pro.ra-tech/giga-ai-agent/' +
            scope + '/' + name + ':' +
            version + '-' + buildNumber
}

def buildImage(name, dockerFilePath, scope, version, buildNumber) {
    def tag = genImageTag(name, scope, version, buildNumber)

    docker.withServer(DOCKER_HOST, 'jenkins-client-cert') {
        docker.withRegistry(SNAPSHOTS_DOCKER_REGISTRY_HOST, 'vault-nexus-deployer') {
            echo "Building image with tag '$tag'"
            def image = docker.build(tag, '-f ' + dockerFilePath + ' .')
            image.push()
            image.push('latest')
        }
    }

    return tag
}

def escapeMd(input, escapeChars) {
    def builder = new StringBuilder()

    input.each { ch ->
        if (escapeChars.contains(ch)) {
            builder.append('\\')
        }
        builder.append(ch)
    }

    return builder.toString()
}

pipeline {
    agent { label 'k8s' }

    options {
        ansiColor('xterm')
    }

    stages {
        stage('Determine Version') {
            steps {
                script {
                    ESCAPED_JOB_NAME = escapeMd(JOB_NAME, MARKDOWN_ESCAPE_CHARS)
                    raTechNotify(message: "🚀 Job *${ESCAPED_JOB_NAME}* started [BUILD](${BUILD_URL}) 🚀", markdown: true)

                    withMaven(globalMavenSettingsConfig: 'maven-config-ra-tech') {
                        PROJECT_VERSION = sh(
                                encoding: 'UTF-8',
                                returnStdout: true,
                                script: './mvnw help:evaluate "-Dexpression=project.version" -B -Dsytle.color=never -q -DforceStdout'
                        ).trim()
                        DEPLOY_GIT_SCOPE =
                                sh(encoding: 'UTF-8', returnStdout: true, script: 'git name-rev --name-only HEAD')
                                        .trim()
                                        .tokenize('/')
                                        .last()
                                        .toLowerCase()
                        echo "Project version: '${PROJECT_VERSION}'"
                        echo "Git branch scope: '${DEPLOY_GIT_SCOPE}'"
                    }
                }
            }
        }

        stage('Build') {
            steps {
                script {
                    println("Building project version: " + PROJECT_VERSION)
                    def logFileName = env.BUILD_TAG + '-build.log'
                    try {
                        withMaven(globalMavenSettingsConfig: 'maven-config-ra-tech', options: [artifactsPublisher(disabled: true)]) {
                            sh "./mvnw --global-settings \$GLOBAL_MVN_SETTINGS --log-file \"$logFileName\" -DskipTests clean package"
                        }
                    } finally {
                        archiveArtifacts(logFileName)
                        sh "rm \"$logFileName\""
                    }
                    println("Build finished")
                }
            }
        }

        stage('Test') {
            steps {
                script {
                    println("Starting build verification")
                    def logFileName = env.BUILD_TAG + '-test.log'
                    try {
                        withMaven(globalMavenSettingsConfig: 'maven-config-ra-tech', options: [artifactsPublisher(disabled: true)]) {
                            docker.withServer(DOCKER_HOST, 'jenkins-client-cert') {
                                sh "./mvnw --global-settings \$GLOBAL_MVN_SETTINGS --log-file \"$logFileName\" verify"
                            }
                        }

                        recordCoverage(
                                tools: [[parser: 'JACOCO', pattern: 'code-coverage/target/site/jacoco-aggregate/jacoco.xml']],
                                id: 'giga-ai-agent-jacoco',
                                name: 'Giga AI Agent JaCoCo Coverage',
                                sourceCodeRetention: 'LAST_BUILD',
                                sourceDirectories: [
                                        [path: 'core/src/main/java'],
                                        [path: 'database/src/main/java'],
                                        [path: 'db-migrate/src/main/java'],
                                        [path: 'domain/src/main/java'],
                                        [path: 'failure/src/main/java'],
                                        [path: 'integration/src/main/java']
                                ]
                        )
                    } finally {
                        archiveArtifacts(logFileName)
                        sh "rm \"$logFileName\""
                    }
                    println("Verification finished")
                }
            }
        }

        stage('Analise with sonarqube') {
            when {
                branch 'main'
            }

            steps {
                withSonarQubeEnv('Sonar RA-Tech') {
                    withMaven(globalMavenSettingsConfig: 'maven-config-ra-tech') {
                        sh './mvnw --global-settings \$GLOBAL_MVN_SETTINGS package org.sonarsource.scanner.maven:sonar-maven-plugin:sonar -DskipTests'
                    }
                }
            }
        }

        stage('Quality gate') {
            when {
                branch 'main'
            }

            steps {
                timeout(time: 10, unit: 'MINUTES') {
                    waitForQualityGate abortPipeline: true
                }
            }
        }

        stage('Deploy to Nexus Snapshots') {
            when {
                not {
                    branch 'release/*'
                }
            }

            steps {
                script {
                    def logFileName = env.BUILD_TAG + '-deploy.log'
                    try {
                        withMaven(globalMavenSettingsConfig: 'maven-config-ra-tech', options: [artifactsPublisher(disabled: true)]) {
                            sh "./mvnw --global-settings \$GLOBAL_MVN_SETTINGS --log-file \"$logFileName\" deploy -Drevision=$PROJECT_VERSION-$DEPLOY_GIT_SCOPE-SNAPSHOT -DskipTests"
                        }
                    } finally {
                        archiveArtifacts(logFileName)
                        sh "rm \"$logFileName\""
                    }

                    println('Deploying to nexus finished')
                }
            }
        }

        stage('Build core docker image') {
            steps {
                script {
                    CORE_APP_IMAGE_TAG = buildImage(
                            'giga-ai-agent-core',
                            'distrib/docker/core/Dockerfile',
                            DEPLOY_GIT_SCOPE,
                            PROJECT_VERSION,
                            currentBuild.number
                    )
                }
            }
        }

        stage('Build core db migrations docker image') {
            steps {
                script {
                    CORE_DB_MIGRATE_IMAGE_TAG = buildImage(
                            'core-db-migrate',
                            'distrib/docker/db-migrate/Dockerfile',
                            DEPLOY_GIT_SCOPE,
                            PROJECT_VERSION,
                            currentBuild.number
                    )
                }
            }
        }

        stage('Trigger deploy pipeline') {
            steps {
                script {
                    def path = BRANCH_NAME.replaceAll("/", "%2F")
                    build(
                            job: "Giga AI Agent Backend CD/$path",
                            wait: false,
                            parameters: [
                                    string(name: 'core_app_image', value: CORE_APP_IMAGE_TAG),
                                    string(name: 'core_db_migrate_image', value: CORE_DB_MIGRATE_IMAGE_TAG)
                            ]
                    )
                }
            }
        }
    }
    post {
        success {
            script{
                raTechNotify(message: "✅ Job *${ESCAPED_JOB_NAME}* completed successfully [BUILD](${BUILD_URL}) ✅", markdown: true)
            }
        }
        failure {
            script {
                raTechNotify(message: "❌ Job *${ESCAPED_JOB_NAME}* failed [BUILD](${BUILD_URL}) ❌", markdown: true)
            }
        }
        aborted {
            script {
                raTechNotify(message: "✋ Job *${ESCAPED_JOB_NAME}* aborted [BUILD](${BUILD_URL}) ✋", markdown: true)
            }
        }
    }
}