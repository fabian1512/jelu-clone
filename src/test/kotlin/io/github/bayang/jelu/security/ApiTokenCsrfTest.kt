package io.github.bayang.jelu.security

import com.fasterxml.jackson.databind.ObjectMapper
import io.github.bayang.jelu.dto.CreateApiTokenDto
import io.github.bayang.jelu.dto.CreateUserDto
import io.github.bayang.jelu.dto.UserDto
import io.github.bayang.jelu.service.ApiTokenService
import io.github.bayang.jelu.service.UserService
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.post
import java.util.Base64

/**
 * CSRF protection must not block API clients that authenticate with a Bearer token,
 * while cookie/basic authenticated writes without an XSRF token stay rejected.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ApiTokenCsrfTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val apiTokenService: ApiTokenService,
    @Autowired private val userService: UserService,
    @Autowired private val objectMapper: ObjectMapper,
) {
    private val login = "csrftokenuser"
    private val password = "1234"
    private lateinit var testUser: UserDto
    private lateinit var rawToken: String

    @BeforeAll
    fun setup() {
        testUser = userService.save(CreateUserDto(login = login, password = password, isAdmin = false))
        rawToken =
            apiTokenService
                .createToken(
                    CreateApiTokenDto(name = "csrf-test", scopes = listOf(TokenScope.BOOKS_WRITE.scopeName)),
                    testUser.id!!,
                ).rawToken
    }

    @AfterAll
    fun tearDown() {
        apiTokenService.findByUserId(testUser.id!!).forEach {
            apiTokenService.revokeToken(it.id, testUser.id!!, isAdmin = true)
        }
        userService.findAll(null).filter { it.login == login }.forEach {
            userService.deleteUser(it.id!!)
        }
    }

    @Test
    fun bearerTokenWritesDoNotNeedCsrfToken() {
        val created =
            mockMvc
                .post("/api/v1/authors") {
                    header(HttpHeaders.AUTHORIZATION, "$BEARER_PREFIX$rawToken")
                    contentType = MediaType.APPLICATION_JSON
                    content = """{"name":"CSRF Testautor"}"""
                }.andExpect { status { is2xxSuccessful() } }
                .andReturn()
        val authorId = objectMapper.readTree(created.response.contentAsString).get("id").asText()

        mockMvc
            .delete("/api/v1/authors/$authorId") {
                header(HttpHeaders.AUTHORIZATION, "$BEARER_PREFIX$rawToken")
            }.andExpect { status { is2xxSuccessful() } }
    }

    @Test
    fun basicAuthWritesStillNeedCsrfToken() {
        val basic = Base64.getEncoder().encodeToString("$login:$password".toByteArray())
        mockMvc
            .post("/api/v1/authors") {
                header(HttpHeaders.AUTHORIZATION, "Basic $basic")
                contentType = MediaType.APPLICATION_JSON
                content = """{"name":"CSRF Basic Testautor"}"""
            }.andExpect { status { isForbidden() } }
    }
}
