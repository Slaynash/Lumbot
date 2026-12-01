package slaynash.lum.bot.discord.slashs;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;

import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.label.Label;
import net.dv8tion.jda.api.components.textinput.TextInput;
import net.dv8tion.jda.api.components.textinput.TextInputStyle;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.interactions.InteractionHook;
import net.dv8tion.jda.api.interactions.callbacks.IReplyCallback;
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions;
import net.dv8tion.jda.api.interactions.commands.build.CommandData;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.modals.Modal;
import slaynash.lum.bot.ConfigManager;
import slaynash.lum.bot.DBConnectionManagerLum;
import slaynash.lum.bot.discord.GuildConfiguration;
import slaynash.lum.bot.discord.Moderation;
import slaynash.lum.bot.utils.ExceptionUtils;

public class SlashConfig extends Slash {
    static final String GUILD_ID_MODAL = "config-guild-id";
    private static final String GUILD_ID_INPUT = "guild-id";

    @Override
    protected CommandData globalSlashData() {
        return Commands.slash("config", "send server config").setDefaultPermissions(DefaultMemberPermissions.DISABLED);
    }

    private static List<ActionRow> configRows(GuildConfiguration config) {
        return List.of(
            ActionRow.of(
                toggleButton("ss", "Scam Shield", config.ScamShield()),
                config.ScamShieldBan() ? Button.danger("ssban", "Scam Shield: Ban") : Button.success("ssban", "Scam Shield: Kick"),
                toggleButton("sscross", "Scam Shield Cross " + (config.ScamShieldBan() ? "Ban" : "Kick"), config.ScamShieldCross()),
                toggleButton("ssdm", "Scam Shield DMs", config.ScamShieldDm())),
            ActionRow.of(
                toggleButton("dll", "DLL Remover", config.DLLRemover()),
                toggleButton("partial", "Partial Log remover", config.MLPartialRemover()),
                toggleButton("general", "General Log remover", config.MLGeneralRemover())),
            ActionRow.of(
                toggleButton("log", "MelonLoader Log scanner", config.MLLogScan()),
                toggleButton("mlr", "MelonLoader AutoReplies", config.MLReplies()),
                toggleButton("reaction", "Log Reactions", config.MLLogReaction())),
            ActionRow.of(
                toggleButton("thanks", "Chatty Lum", config.LumReplies()),
                toggleButton("dad", "Dad Jokes", config.DadJokes())),
            ActionRow.of(Button.danger("delete", "Delete this message")));
    }

    private static GuildConfiguration.Setting settingForButton(String id) {
        return switch (id) {
            case "ss" -> GuildConfiguration.Setting.SCAMSHIELD;
            case "ssban" -> GuildConfiguration.Setting.SSBAN;
            case "sscross" -> GuildConfiguration.Setting.SSCROSS;
            case "ssdm" -> GuildConfiguration.Setting.SSDM;
            case "dll" -> GuildConfiguration.Setting.DLLREMOVER;
            case "partial" -> GuildConfiguration.Setting.PARTIALLOGREMOVER;
            case "general" -> GuildConfiguration.Setting.GENERALLOGREMOVER;
            case "log" -> GuildConfiguration.Setting.LOGSCAN;
            case "mlr" -> GuildConfiguration.Setting.MLREPLIES;
            case "reaction" -> GuildConfiguration.Setting.LOGREACTION;
            case "thanks" -> GuildConfiguration.Setting.LUMREPLIES;
            case "dad" -> GuildConfiguration.Setting.DADJOKES;
            default -> throw new IllegalArgumentException("Unknown config button: " + id);
        };
    }

    private static void sendReply(IReplyCallback event, String guildID) {
        if (!ConfigManager.mainBot) {
            event.reply("Lum is running on Backup mode. Database is in readonly mode and can't be changed atm.").setEphemeral(true).queue();
            return;
        }
        try {
            if (!guildID.matches("^\\d{18,19}$")) {
                event.reply("Invalid Guild ID. Please make sure that you are using the digit ID. https://support.discord.com/hc/en-us/articles/206346498").setEphemeral(true).queue();
                return;
            }
            Guild guild = event.getJDA().getGuildById(guildID);
            if (guild == null) {
                event.reply("Guild was not found.").queue();
                return;
            }
            event.deferReply().queue(hook -> {
                try {
                    if (!Moderation.getAdmins(guild).contains(event.getUser().getIdLong())) {
                        hook.sendMessage("You do not have permissions to use this command for the guild " + guild.getName()).setEphemeral(true).queue();
                        hook.deleteOriginal().queue();
                        return;
                    }
                    GuildConfiguration guildconfig = requireGuildConfig(guildID);
                    System.out.println("Sent config for " + guild.getName());
                    hook.editOriginal("Server Config for " + guild.getName() + ": " + guildID)
                        .setComponents(configRows(guildconfig)).queue();
                }
                catch (Exception e) {
                    ExceptionUtils.reportException("An error has occurred while sending Slash Reply:", e);
                    hook.editOriginal("Unable to load server configuration. Please try again later.").queue();
                }
            });
        }
        catch (Exception e) {
            ExceptionUtils.reportException("An error has occurred while sending Slash Reply:", e);
            if (!event.isAcknowledged())
                event.reply("Unable to load server configuration. Please try again later.").setEphemeral(true).queue();
        }
    }

    @Override
    public void slashRun(SlashCommandInteractionEvent event) {
        if (event.getChannelType() == ChannelType.PRIVATE) {
            if (!ConfigManager.mainBot) {
                event.reply("Lum is running on Backup mode. Database is in readonly mode and can't be changed atm.").setEphemeral(true).queue();
                return;
            }
            TextInput guildId = TextInput.create(GUILD_ID_INPUT, TextInputStyle.SHORT)
                .setRequiredRange(18, 19)
                .setPlaceholder("Enter the server's numeric ID")
                .build();
            event.replyModal(Modal.create(GUILD_ID_MODAL, "Server configuration")
                .addComponents(Label.of("Server ID", guildId))
                .build()).queue();
        }
        else
            sendReply(event, event.getGuild().getId());
    }

    static void modalSubmit(ModalInteractionEvent event) {
        if (event.getChannelType() != ChannelType.PRIVATE) {
            event.reply("This form can only be used in a DM.").setEphemeral(true).queue();
            return;
        }
        var guildId = event.getValue(GUILD_ID_INPUT);
        if (guildId == null) {
            event.reply("Server ID is missing. Please run /config again.").setEphemeral(true).queue();
            return;
        }
        sendReply(event, guildId.getAsString().trim());
    }

    @Override
    protected List<String> buttonList() {
        return Arrays.asList("ss", "ssban", "sscross", "ssdm", "dll", "partial", "general", "log", "mlr", "reaction", "thanks", "dad", "delete");
    }

    private static GuildConfiguration requireGuildConfig(String guildID) {
        GuildConfiguration config = DBConnectionManagerLum.getGuildConfig(guildID);
        if (config == null)
            throw new IllegalStateException("Unable to load configuration for guild " + guildID);
        return config;
    }

    private static Button toggleButton(String id, String label, boolean enabled) {
        String text = label + (enabled ? ": On" : ": Off");
        return enabled ? Button.success(id, text) : Button.danger(id, text);
    }

    private static boolean settingValue(GuildConfiguration config, GuildConfiguration.Setting setting) {
        return switch (setting) {
            case SCAMSHIELD -> config.ScamShield();
            case SSBAN -> config.ScamShieldBan();
            case SSCROSS -> config.ScamShieldCross();
            case SSDM -> config.ScamShieldDm();
            case DLLREMOVER -> config.DLLRemover();
            case PARTIALLOGREMOVER -> config.MLPartialRemover();
            case GENERALLOGREMOVER -> config.MLGeneralRemover();
            case LOGSCAN -> config.MLLogScan();
            case MLREPLIES -> config.MLReplies();
            case LOGREACTION -> config.MLLogReaction();
            case LUMREPLIES -> config.LumReplies();
            case DADJOKES -> config.DadJokes();
            default -> throw new IllegalArgumentException("Not a configurable button setting: " + setting);
        };
    }

    @Override
    public void buttonClick(ButtonInteractionEvent event) {
        if (!ConfigManager.mainBot) {
            event.reply("Lum is running on Backup mode. Database is in readonly mode and can't be changed atm.").setEphemeral(true).queue();
            return;
        }
        InteractionHook interactionhook = event.deferEdit().complete();
        try {
            String[] message = event.getMessage().getContentRaw().split(": ");
            if (message.length < 2 || !message[message.length - 1].matches("^\\d{18,19}$")) {
                interactionhook.sendMessage("Can not find Guild ID. Please resend the config command.").setEphemeral(true).queue();
                return;
            }
            String guildID = message[message.length - 1];
            Guild guild = event.getJDA().getGuildById(guildID);
            if (guild == null) {
                interactionhook.sendMessage("Guild was not found.").setEphemeral(true).queue();
                return;
            }
            if (Moderation.getAdmins(guild).contains(event.getUser().getIdLong())) {
                if (event.getComponentId().equals("delete")) {
                    interactionhook.deleteOriginal().queue();
                    return;
                }

                GuildConfiguration.Setting setting = settingForButton(event.getComponentId());
                GuildConfiguration previous = requireGuildConfig(guildID);
                boolean value = !settingValue(previous, setting);
                DBConnectionManagerLum.setGuildSetting(guildID, setting.string, value);
                GuildConfiguration updated = requireGuildConfig(guildID);
                interactionhook.editOriginalComponents(configRows(updated)).queue();
                if (settingValue(updated, setting) != value) {
                    interactionhook.sendMessage("Unable to update the setting. Please try again.").setEphemeral(true).queue();
                    return;
                }
                if (setting == GuildConfiguration.Setting.SCAMSHIELD || setting == GuildConfiguration.Setting.SSBAN)
                    checkBanPerm(event, guild, updated.ScamShieldBan());
                else if (setting == GuildConfiguration.Setting.DLLREMOVER)
                    checkDllRemovePerm(event, guild);
            }
            else {
                interactionhook.sendMessage("You do not have permissions to edit settings for " + guild.getName()).setEphemeral(true).queue();
            }
        }
        catch (Exception e) {
            ExceptionUtils.reportException("An error has occurred while updating buttons:", event.getChannel().getName(), e);
            interactionhook.sendMessage("Unable to update server configuration. Please try again later.").setEphemeral(true).queue();
        }
    }

    private void checkBanPerm(ButtonInteractionEvent event, Guild guild, boolean ban) {
        String message = "";
        if (ban) {
            if (!guild.getSelfMember().hasPermission(Permission.BAN_MEMBERS)) {
                if (guild.getSelfMember().hasPermission(Permission.KICK_MEMBERS))
                    message = "I don't have ban permission but I will kick scammers instead.";
                else
                    message = "I don't have ban permission so I can't remove scammers should they appear.";
            }
        }
        else {
            if (!guild.getSelfMember().hasPermission(Permission.KICK_MEMBERS))
                message = "I don't have kick permission so I can't remove scammers should they appear.";
            if (!guild.getSelfMember().hasPermission(Permission.MESSAGE_MANAGE) && !guild.getSelfMember().hasPermission(Permission.BAN_MEMBERS))
                message = "I can't clean up messages after I removed the scammer. I need either Manage Messages or Ban permission.";
        }
        if (message.isEmpty())
            return;
        final String finalMessage = message;
        if (event.getChannelType() == ChannelType.PRIVATE || !event.getGuild().getSelfMember().hasPermission(event.getChannel().asGuildMessageChannel(), Permission.MESSAGE_SEND)) {
            event.getUser().openPrivateChannel().flatMap(channel -> channel.sendMessage(finalMessage)).delay(Duration.ofSeconds(60)).flatMap(Message::delete).queue();
        }
        else {
            event.getChannel().asGuildMessageChannel().sendMessage(finalMessage).delay(Duration.ofSeconds(30)).flatMap(Message::delete).queue(null, e -> { });
        }
    }
    private void checkDllRemovePerm(ButtonInteractionEvent event, Guild guild) {
        if (!guild.getSelfMember().hasPermission(Permission.MESSAGE_MANAGE)) {
            final String message = "I don't have manage message permission so I can't remove dll and zip files.";
            if (event.getChannelType() == ChannelType.PRIVATE || !event.getGuild().getSelfMember().hasPermission(event.getChannel().asGuildMessageChannel(), Permission.MESSAGE_SEND)) {
                event.getUser().openPrivateChannel().flatMap(channel -> channel.sendMessage(message)).delay(Duration.ofSeconds(60)).flatMap(Message::delete).queue(null, e -> { });
            }
            else {
                event.getChannel().asGuildMessageChannel().sendMessage(message).delay(Duration.ofSeconds(30)).flatMap(Message::delete).queue();
            }
        }
    }
}
