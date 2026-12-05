package io.github.sadami3066.sora.host.server

import io.github.sadami3066.sora.host.core.SoraController
import io.github.sadami3066.sora.runtime.GroupDispatchMode
import io.github.sadami3066.sora.runtime.GroupMessageImage
import io.github.sadami3066.sora.runtime.GroupWorkingDir
import io.github.sadami3066.sora.runtime.QuestionAnswer
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import kotlinx.coroutines.CancellationException

internal fun Route.installGroupRoutes(controller: SoraController) {
    get("/v1/groups") {
        val refresh = call.request.queryParameters["refresh"] == "1" ||
            call.request.queryParameters["refresh"].equals("true", ignoreCase = true)
        val groups = if (refresh) {
            runCatching { controller.groupCoordinator.syncGroupsFromRelay() }
                .getOrElse { controller.groupCoordinator.listGroups() }
        } else {
            controller.groupCoordinator.listGroups()
        }
        call.respond(groups.map { it.toDto() })
    }

    post("/v1/groups") {
        handleGroupCall(call) {
            val req = call.receive<CreateGroupRequest>()
            val wd = req.workingDir?.let { GroupWorkingDir(it.deviceId.trim(), it.path.trim()) }
            val created = controller.groupCoordinator.createGroup(
                name = req.name,
                projectBrief = req.projectBrief,
                workingDir = wd,
                memberBotRefs = req.memberBotRefs,
            )
            call.respond(HttpStatusCode.Created, created.toDto())
        }
    }

    get("/v1/groups/{id}") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            val group = controller.groupCoordinator.getGroup(id)
                ?: throw NoSuchElementException("Group not found: $id")
            call.respond(group.toDto())
        }
    }

    patch("/v1/groups/{id}") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            val req = call.receive<UpdateGroupRequest>()
            val wd = req.workingDir?.let { GroupWorkingDir(it.deviceId.trim(), it.path.trim()) }
            val updated = controller.groupCoordinator.updateGroup(
                groupId = id,
                name = req.name,
                projectBrief = req.projectBrief,
                workingDir = wd,
                clearWorkingDir = req.clearWorkingDir,
            )
            call.respond(updated.toDto())
        }
    }

    delete("/v1/groups/{id}") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            controller.groupCoordinator.deleteGroup(id)
            call.respond(HealthResponse(ok = true))
        }
    }

    post("/v1/groups/{id}/members") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            val req = call.receive<InviteGroupMembersRequest>()
            val updated = controller.groupCoordinator.inviteMembers(id, req.botRefs)
            call.respond(updated.toDto())
        }
    }

    delete("/v1/groups/{id}/members/{botRef}") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            val botRef = call.parameters["botRef"].orEmpty()
            val updated = controller.groupCoordinator.kickMember(id, botRef)
            call.respond(updated.toDto())
        }
    }

    get("/v1/groups/{id}/messages") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            val limit = call.request.queryParameters["limit"]?.toIntOrNull() ?: 40
            val before = call.request.queryParameters["before"]?.toLongOrNull()
            val page = controller.groupCoordinator.listMessages(id, limit = limit, beforeSeq = before)
            call.respond(page.toDto())
        }
    }

    post("/v1/groups/{id}/messages") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            val req = call.receive<SendGroupMessageRequest>()
            val images = req.images.map { GroupMessageImage(data = it.data, mimeType = it.mimeType, name = it.name) }
            val created = controller.groupCoordinator.sendMessage(
                groupId = id,
                text = req.text,
                images = images,
                targetBotRefs = req.targetBotRefs,
                mode = GroupDispatchMode.fromWire(req.mode),
            )
            call.respond(HttpStatusCode.Created, created.toDto())
        }
    }

    post("/v1/groups/{id}/stop") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            val req = runCatching { call.receive<StopGroupRequest?>() }.getOrNull() ?: StopGroupRequest()
            controller.groupCoordinator.stopGroup(
                groupId = id,
                botRef = req.botRef,
                messageId = req.messageId,
                cancelQueued = req.cancelQueued,
            )
            call.respond(HealthResponse(ok = true))
        }
    }

    delete("/v1/groups/{id}/queue/{messageId}/{botRef}") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            val messageId = call.parameters["messageId"].orEmpty()
            val botRef = call.parameters["botRef"].orEmpty()
            val updated = controller.groupCoordinator.cancelQueuedReply(id, messageId, botRef)
            call.respond(updated.toDto())
        }
    }

    post("/v1/groups/{id}/queue/{messageId}/{botRef}/promote") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            val messageId = call.parameters["messageId"].orEmpty()
            val botRef = call.parameters["botRef"].orEmpty()
            val updated = controller.groupCoordinator.promoteQueuedReply(id, messageId, botRef)
            call.respond(updated.toDto())
        }
    }

    post("/v1/groups/{id}/messages/{messageId}/retry") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            val messageId = call.parameters["messageId"].orEmpty()
            val req = call.receive<RetryGroupReplyRequest>()
            val retried = controller.groupCoordinator.retryReply(id, messageId, req.botRef)
            call.respond(retried.toDto())
        }
    }

    post("/v1/groups/{id}/messages/{messageId}/questions/{requestId}/answer") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            val messageId = call.parameters["messageId"].orEmpty()
            val requestId = call.parameters["requestId"].orEmpty()
            val req = call.receive<AnswerGroupQuestionRequest>()
            val answers = req.answers.map {
                QuestionAnswer(
                    questionId = it.questionId,
                    selected = it.selected,
                    custom = it.custom,
                    skipped = it.skipped,
                )
            }
            controller.groupCoordinator.answerReplyQuestion(
                groupId = id,
                messageId = messageId,
                botRef = req.botRef,
                requestId = requestId,
                answers = answers,
            )
            call.respond(HealthResponse(ok = true))
        }
    }

    post("/v1/groups/{id}/messages/{messageId}/questions/{requestId}/cancel") {
        handleGroupCall(call) {
            val id = call.parameters["id"].orEmpty()
            val messageId = call.parameters["messageId"].orEmpty()
            val requestId = call.parameters["requestId"].orEmpty()
            val req = call.receive<CancelGroupQuestionRequest>()
            controller.groupCoordinator.cancelReplyQuestion(
                groupId = id,
                messageId = messageId,
                botRef = req.botRef,
                requestId = requestId,
            )
            call.respond(HealthResponse(ok = true))
        }
    }
}

private suspend inline fun handleGroupCall(
    call: ApplicationCall,
    block: () -> Unit,
) {
    try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (err: IllegalArgumentException) {
        call.respond(HttpStatusCode.BadRequest, ApiErrorResponse(err.message ?: "Invalid request"))
    } catch (err: NoSuchElementException) {
        call.respond(HttpStatusCode.NotFound, ApiErrorResponse(err.message ?: "Not found"))
    } catch (err: IllegalStateException) {
        call.respond(HttpStatusCode.Conflict, ApiErrorResponse(err.message ?: "Conflict"))
    }
}
